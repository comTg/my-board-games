use anyhow::{Context, Result, bail, ensure};
use iroh::{Endpoint, EndpointAddr, endpoint::Connection};
use std::time::Duration;
use tokio::{
    sync::mpsc,
    time::{MissedTickBehavior, interval, timeout},
};

use crate::transport::Event;

pub const ALPN: &[u8] = b"my-board-games/friends/1";
const REQUEST_TIMEOUT: Duration = Duration::from_secs(4);
const PROBE: u8 = 1;
const INVITE_GOMOKU: u8 = 2;
const ACK: u8 = 0;

pub async fn monitor(
    endpoint: &Endpoint,
    friend: EndpointAddr,
    mut commands: mpsc::Receiver<()>,
    emit: &impl Fn(Event),
) -> Result<()> {
    emit(Event::FriendReady);
    let listen = async {
        while let Some(incoming) = endpoint.accept().await {
            let exchange = async {
                let conn = incoming.await?;
                ensure!(conn.remote_id() == friend.id, "not a paired peer");
                receive(conn, emit).await
            };
            // A malformed or unpaired connection does not terminate the listener.
            let _ = timeout(REQUEST_TIMEOUT, exchange).await;
        }
        bail!("好友连接已关闭")
    };
    let probe = async {
        let mut previous = None;
        let mut refresh = interval(Duration::from_secs(3));
        refresh.set_missed_tick_behavior(MissedTickBehavior::Delay);
        loop {
            refresh.tick().await;
            let online = deliver(endpoint, &friend, PROBE).await;
            if previous != Some(online) {
                previous = Some(online);
                emit(Event::FriendPresence { online });
            }
        }
    };
    let invite = async {
        while commands.recv().await.is_some() {
            let delivered = deliver(endpoint, &friend, INVITE_GOMOKU).await;
            emit(Event::FriendInviteResult { delivered });
        }
        Ok(())
    };
    tokio::select! {
        result = listen => result,
        _ = probe => unreachable!(),
        result = invite => result,
    }
}

async fn receive(conn: Connection, emit: &impl Fn(Event)) -> Result<()> {
    let (mut send, mut recv) = conn.accept_bi().await?;
    match recv.read_to_end(1).await?.as_slice() {
        [PROBE] => (),
        [INVITE_GOMOKU] => emit(Event::FriendInviteReceived),
        _ => bail!("invalid friend request"),
    }
    send.write_all(&[ACK]).await?;
    send.finish()?;
    send.stopped().await?;
    Ok(())
}

async fn deliver(endpoint: &Endpoint, friend: &EndpointAddr, request: u8) -> bool {
    let exchange = async {
        let conn = endpoint.connect(friend.clone(), ALPN).await?;
        let (mut send, mut recv) = conn.open_bi().await?;
        send.write_all(&[request]).await?;
        send.finish()?;
        ensure!(
            recv.read_to_end(1).await? == [ACK],
            "invalid friend acknowledgement"
        );
        Ok::<_, anyhow::Error>(())
    };
    timeout(REQUEST_TIMEOUT, exchange)
        .await
        .context("friend request timed out")
        .and_then(|result| result)
        .is_ok()
}
