use super::*;
use iroh_relay::{
    server::{CertConfig, RelayConfig, Server, ServerConfig, TlsConfig},
    tls::CaTlsConfig,
};
use rcgen::CertifiedKey;
use rustls::pki_types::PrivatePkcs8KeyDer;
use tokio::sync::mpsc;

async fn local_relay() -> Result<(Server, String, CaTlsConfig)> {
    let CertifiedKey { cert, signing_key } =
        rcgen::generate_simple_self_signed(vec!["127.0.0.1".into()])?;
    let cert = cert.der().clone();
    let server_tls = rustls::ServerConfig::builder_with_provider(
        rustls::crypto::ring::default_provider().into(),
    )
    .with_safe_default_protocol_versions()?
    .with_no_client_auth()
    .with_single_cert(
        vec![cert.clone()],
        PrivatePkcs8KeyDer::from(signing_key.serialize_der()).into(),
    )?;
    let loopback = ([127, 0, 0, 1], 0);
    let mut config = RelayConfig::new(loopback);
    config.tls = Some(TlsConfig::new(
        loopback,
        CertConfig::Manual {
            server_config: server_tls,
        },
    ));
    let mut server_config = ServerConfig::default();
    server_config.relay = Some(config);
    let server = Server::spawn(server_config).await?;
    let relay = format!(
        "https://{}",
        server.https_addr().context("no local TLS relay")?
    );
    Ok((server, relay, CaTlsConfig::custom_roots(vec![cert])))
}

#[tokio::test]
async fn echo_via_local_tls_relay_with_both_udp_transports_disabled() -> Result<()> {
    let (server, relay, roots) = local_relay().await?;
    let host_roots = roots.clone();
    let host_relay = relay.clone();
    let (send, mut events) = mpsc::unbounded_channel();
    let cancel = CancellationToken::new();
    let host_cancel = cancel.clone();
    let host = tokio::spawn(async move {
        run_with_builder(
            SecretKey::from_bytes(&[1; 32]),
            Operation::Host { relay: host_relay },
            true,
            host_cancel,
            |event| {
                let _ = send.send(event);
            },
            |builder| builder.ca_tls_config(host_roots),
        )
        .await
    });
    let exchange = async {
        let Some(Event::Ready { invitation, .. }) = events.recv().await else {
            bail!("host did not issue an invitation");
        };
        let message = "你好，回显 ♟️".to_string();
        let (send, mut joined) = mpsc::unbounded_channel();
        run_with_builder(
            SecretKey::from_bytes(&[2; 32]),
            Operation::Join {
                relay,
                invitation,
                message: message.clone(),
            },
            true,
            CancellationToken::new(),
            |event| {
                let _ = send.send(event);
            },
            |builder| builder.ca_tls_config(roots),
        )
        .await?;
        assert!(matches!(joined.recv().await, Some(Event::Joining { .. })));
        for event in [events.recv().await, joined.recv().await] {
            let Some(Event::Echo {
                message: got,
                end_path,
                ..
            }) = event
            else {
                bail!("expected a successful echo on both peers");
            };
            assert_eq!(got, message);
            assert_eq!(end_path, Path::Relay);
        }
        Ok::<_, anyhow::Error>(())
    };
    let result = timeout(Duration::from_secs(30), exchange).await;
    cancel.cancel();
    host.await??;
    server.shutdown().await?;
    result.context("local relay exchange timed out")?
}

#[tokio::test]
async fn paired_peer_appears_online_receives_invite_and_goes_offline() -> Result<()> {
    let (server, relay, roots) = local_relay().await?;
    let start = |key, other: PublicKey| {
        let (invite, commands) = mpsc::channel(1);
        let (events, receiver) = mpsc::unbounded_channel();
        let operation = Operation::Friends {
            relay: relay.clone(),
            friend: other.to_string(),
            commands,
        };
        let cancel = CancellationToken::new();
        let active = cancel.clone();
        let roots = roots.clone();
        let task = tokio::spawn(async move {
            run_with_builder(
                key,
                operation,
                true,
                active,
                |event| {
                    let _ = events.send(event);
                },
                |builder| builder.ca_tls_config(roots),
            )
            .await
        });
        (invite, receiver, cancel, task)
    };
    let a = SecretKey::from_bytes(&[3; 32]);
    let b = SecretKey::from_bytes(&[4; 32]);
    let a_id = a.public();
    let (invite, mut a_events, a_cancel, a_task) = start(a, b.public());
    let exchange = async {
        wait_for(&mut a_events, |ev| {
            matches!(ev, Event::FriendPresence { online: false })
        })
        .await?;
        let (_b_sender, mut b_events, b_cancel, b_task) = start(b, a_id);
        let test = async {
            wait_for(&mut a_events, |ev| {
                matches!(ev, Event::FriendPresence { online: true })
            })
            .await?;
            invite.send(()).await?;
            wait_for(&mut b_events, |ev| {
                matches!(ev, Event::FriendInviteReceived)
            })
            .await?;
            wait_for(&mut a_events, |ev| {
                matches!(ev, Event::FriendInviteResult { delivered: true })
            })
            .await
        }
        .await;
        b_cancel.cancel();
        b_task.await??;
        test?;
        wait_for(&mut a_events, |ev| {
            matches!(ev, Event::FriendPresence { online: false })
        })
        .await
    }
    .await;
    a_cancel.cancel();
    a_task.await??;
    server.shutdown().await?;
    exchange
}

async fn wait_for(
    events: &mut mpsc::UnboundedReceiver<Event>,
    matches: impl Fn(&Event) -> bool,
) -> Result<()> {
    timeout(Duration::from_secs(12), async {
        while let Some(event) = events.recv().await {
            if matches(&event) {
                return Ok(());
            }
        }
        bail!("friend session closed before the expected event")
    })
    .await
    .context("friend event timed out")?
}
