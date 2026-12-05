use anyhow::{Context, Result, bail, ensure};
use iroh::{
    Endpoint, EndpointAddr, PublicKey, RelayMode, RelayUrl, SecretKey, TransportAddr,
    endpoint::{Builder, Connection, presets},
};
use serde::Serialize;
use std::time::Duration;
use tokio::{sync::mpsc, time::timeout};
use tokio_util::sync::CancellationToken;

use crate::{
    friends,
    protocol::{ALPN, Invitation, MAX_FRAME, MAX_MESSAGE, Request, parse_relay},
};

#[cfg(test)]
#[path = "relay_test.rs"]
mod tests;

const ONLINE_TIMEOUT: Duration = Duration::from_secs(20);
const ECHO_TIMEOUT: Duration = Duration::from_secs(15);

#[derive(Serialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum Event {
    Ready {
        invitation: String,
        relay: String,
    },
    Joining {
        relay: String,
    },
    Echo {
        message: String,
        start_path: Path,
        end_path: Path,
        peer: String,
    },
    FriendReady,
    FriendPresence {
        online: bool,
    },
    FriendInviteReceived,
    FriendInviteResult {
        delivered: bool,
    },
    Error {
        message: String,
    },
}

#[derive(Copy, Clone, Serialize, PartialEq, Eq, Debug)]
#[serde(rename_all = "snake_case")]
pub enum Path {
    Direct,
    Relay,
    Unknown,
}

pub enum Operation {
    Host {
        relay: String,
    },
    Join {
        relay: String,
        invitation: String,
        message: String,
    },
    Friends {
        relay: String,
        friend: String,
        commands: mpsc::Receiver<()>,
    },
}

enum Exchange {
    Host,
    Join(PublicKey, Request),
    Friends(EndpointAddr, mpsc::Receiver<()>),
}

pub async fn run(
    secret: SecretKey,
    operation: Operation,
    relay_only: bool,
    cancel: CancellationToken,
    emit: impl Fn(Event),
) -> Result<()> {
    run_with_builder(secret, operation, relay_only, cancel, emit, |builder| {
        builder
    })
    .await
}

async fn run_with_builder(
    secret: SecretKey,
    operation: Operation,
    relay_only: bool,
    cancel: CancellationToken,
    emit: impl Fn(Event),
    configure: impl FnOnce(Builder) -> Builder,
) -> Result<()> {
    let (relay, exchange) = match operation {
        Operation::Host { relay } => (parse_relay(relay.trim())?, Exchange::Host),
        Operation::Join {
            relay,
            invitation,
            message,
        } => {
            let invitation = Invitation::decode(invitation.trim())?;
            let relay = parse_relay(relay.trim())?;
            let host = invitation.host()?;
            ensure!(host != secret.public(), "不能使用本机邀请码加入自己的房间");
            let request = invitation.request(message)?;
            emit(Event::Joining {
                relay: relay.to_string(),
            });
            (relay, Exchange::Join(host, request))
        }
        Operation::Friends {
            relay,
            friend,
            commands,
        } => {
            let relay = parse_relay(&relay)?;
            let id: PublicKey = friend.parse().context("已配对的设备身份无效")?;
            ensure!(id != secret.public(), "不能与本机配对");
            let friend = EndpointAddr::from_parts(id, [TransportAddr::Relay(relay.clone())]);
            (relay, Exchange::Friends(friend, commands))
        }
    };
    let alpn = match &exchange {
        Exchange::Friends(..) => friends::ALPN,
        _ => ALPN,
    };
    let builder = configure(Endpoint::builder(presets::Minimal))
        .secret_key(secret)
        .alpns(vec![alpn.to_vec()])
        .relay_mode(RelayMode::Custom([relay.clone()].into_iter().collect()));
    let builder = if relay_only {
        builder.clear_ip_transports()
    } else {
        builder
    };
    let endpoint = tokio::select! {
        biased;
        _ = cancel.cancelled() => return Ok(()),
        result = builder.bind() => result.context("无法启动网络端点")?,
    };
    let exchange = async {
        timeout(ONLINE_TIMEOUT, endpoint.online())
            .await
            .context("中继连接超时，请检查网络和 HTTPS 地址")?;
        match exchange {
            Exchange::Host => host(&endpoint, &relay, &emit).await.map(Some),
            Exchange::Join(host, request) => join(&endpoint, relay, host, request).await.map(Some),
            Exchange::Friends(friend, commands) => {
                friends::monitor(&endpoint, friend, commands, &emit).await?;
                Ok(None)
            }
        }
    };
    let result = tokio::select! {
        biased;
        _ = cancel.cancelled() => Ok(None),
        result = exchange => result,
    };
    endpoint.close().await;
    if let Some(event) = result? {
        emit(event);
    }
    Ok(())
}

async fn host(endpoint: &Endpoint, relay: &RelayUrl, emit: &impl Fn(Event)) -> Result<Event> {
    let invite = Invitation::new(endpoint.id())?;
    emit(Event::Ready {
        invitation: invite.encode()?,
        relay: relay.to_string(),
    });
    while let Some(incoming) = endpoint.accept().await {
        let request = async {
            let connection = incoming.await?;
            let (send, mut recv) = connection.accept_bi().await?;
            let request: Request = serde_json::from_slice(&recv.read_to_end(MAX_FRAME).await?)?;
            ensure!(invite.accepts(&request), "邀请校验失败");
            Ok::<_, anyhow::Error>((connection, send, request))
        };
        let Ok(Ok((connection, mut send, request))) = timeout(ECHO_TIMEOUT, request).await else {
            // Invalid or stalled attempts never consume the one-time invitation.
            continue;
        };
        // At this point the invite is consumed by this authenticated connection,
        // even if the connection drops before the response arrives.
        let start_path = selected_path(&connection);
        timeout(ECHO_TIMEOUT, async {
            send.write_all(request.message.as_bytes()).await?;
            send.finish()?;
            ensure!(send.stopped().await?.is_none(), "对方停止接收回显");
            Ok::<_, anyhow::Error>(())
        })
        .await
        .context("发送回显超时")?
        .context("发送回显失败")?;
        return Ok(Event::Echo {
            message: request.message,
            start_path,
            end_path: selected_path(&connection),
            peer: connection.remote_id().to_string(),
        });
    }
    bail!("房间连接已关闭")
}

async fn join(
    endpoint: &Endpoint,
    relay: RelayUrl,
    host: PublicKey,
    request: Request,
) -> Result<Event> {
    let addr = EndpointAddr::from_parts(host, [TransportAddr::Relay(relay)]);
    let conn = timeout(ONLINE_TIMEOUT, endpoint.connect(addr, ALPN))
        .await
        .context("连接房主超时，请确认房间仍在等待")?
        .context("无法连接房主，请确认房间仍在等待")?;
    let start_path = selected_path(&conn);
    let got = timeout(ECHO_TIMEOUT, async {
        let (mut send, mut recv) = conn.open_bi().await?;
        send.write_all(&serde_json::to_vec(&request)?).await?;
        send.finish()?;
        Ok::<_, anyhow::Error>(recv.read_to_end(MAX_MESSAGE).await?)
    })
    .await
    .context("等待房主回显超时")?
    .context("回显失败，邀请码可能已失效")?;
    ensure!(
        got == request.message.as_bytes(),
        "收到的回显与发送内容不一致"
    );
    Ok(Event::Echo {
        message: request.message,
        start_path,
        end_path: selected_path(&conn),
        peer: conn.remote_id().to_string(),
    })
}

fn selected_path(conn: &Connection) -> Path {
    match conn.paths().iter().find(|path| path.is_selected()) {
        Some(path) if path.is_ip() => Path::Direct,
        Some(path) if path.is_relay() => Path::Relay,
        _ => Path::Unknown,
    }
}
