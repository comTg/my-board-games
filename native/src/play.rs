//! Authenticated JSON request/response transport. Application authorization belongs to Kotlin.
use std::{
    collections::HashMap,
    sync::{
        Arc, LazyLock, Mutex, Weak,
        atomic::{AtomicBool, AtomicI64, Ordering},
        mpsc as shutdown_signal,
    },
    time::Duration,
};

use anyhow::{Result, bail, ensure};
use iroh::{
    Endpoint, EndpointAddr, PublicKey, RelayMode, RelayUrl, SecretKey, TransportAddr,
    endpoint::{Builder, Incoming, QuicTransportConfig, presets},
};
use jni::{
    JNIEnv,
    objects::{JByteArray, JClass, JString},
    sys::{jboolean, jlong, jstring},
};
use serde::Serialize;
use tokio::{
    sync::{Mutex as AsyncMutex, mpsc, oneshot},
    task::JoinSet,
    time::{Instant, timeout, timeout_at},
};
use tokio_util::sync::CancellationToken;

use crate::{RUNTIME, identity, protocol::parse_relay, report_start};

const ALPN: &[u8] = b"my-board-games/play/1";
const MAX_BODY: usize = 8 * 1024;
const MAX_ID: usize = 128;
const MAX_INBOUND: usize = 8;
const MAX_OUTBOUND: usize = 4;
const REQUEST_CAPACITY: usize = 16;
const EVENT_CAPACITY: usize = 32;
const ONLINE_TIMEOUT: Duration = Duration::from_secs(20);
const EXCHANGE_TIMEOUT: Duration = Duration::from_secs(6);
const CLOSE_WAIT: Duration = Duration::from_secs(2);

#[derive(Serialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum Event {
    Ready {
        peer: String,
    },
    Incoming {
        peer: String,
        inbound: jlong,
        body: String,
    },
    Reply {
        id: String,
        body: String,
    },
    Unreachable {
        id: String,
    },
    Error {
        message: &'static str,
    },
}

struct Request {
    peer: PublicKey,
    id: String,
    body: String,
    deadline: Instant,
    result: mpsc::OwnedPermit<Event>,
}

type Pending = Mutex<HashMap<jlong, oneshot::Sender<String>>>;

struct Session {
    local: PublicKey,
    cancel: CancellationToken,
    ready: AtomicBool,
    requests: mpsc::Sender<Request>,
    pending: Pending,
    events: Mutex<mpsc::Receiver<Event>>,
}

#[derive(Default)]
struct Registry {
    sessions: HashMap<jlong, Arc<Handle>>,
    // Iroh relays route by endpoint identity. Do not rebind until the old
    // endpoint has drained connections and released its relay connection.
    bindings: HashMap<PublicKey, Weak<AsyncMutex<()>>>,
}

static REGISTRY: LazyLock<Mutex<Registry>> = LazyLock::new(Mutex::default);
static NEXT_SESSION: AtomicI64 = AtomicI64::new(1);
static NEXT_INBOUND: AtomicI64 = AtomicI64::new(1);

impl Session {
    fn request(&self, events: &mpsc::Sender<Event>, peer: &str, id: String, body: String) -> bool {
        if !self.ready.load(Ordering::Acquire)
            || self.cancel.is_cancelled()
            || id.is_empty()
            || id.len() > MAX_ID
            || !valid_body(&body)
        {
            return false;
        }
        let Ok(peer) = peer.parse::<PublicKey>() else {
            return false;
        };
        if self.local == peer {
            return false;
        }
        let Ok(slot) = self.requests.try_reserve() else {
            return false;
        };
        // Backpressure instead of dropping the result of an accepted request.
        let Ok(result) = events.clone().try_reserve_owned() else {
            return false;
        };
        slot.send(Request {
            peer,
            id,
            body,
            deadline: Instant::now() + EXCHANGE_TIMEOUT,
            result,
        });
        true
    }

    fn reply(&self, inbound: jlong, body: String) -> bool {
        if self.cancel.is_cancelled() || !valid_body(&body) {
            return false;
        }
        self.pending
            .lock()
            .ok()
            .and_then(|mut entries| entries.remove(&inbound))
            .is_some_and(|reply| reply.send(body).is_ok())
    }
}

struct Handle {
    session: Arc<Session>,
    events: mpsc::WeakSender<Event>,
    stopped: Mutex<shutdown_signal::Receiver<()>>,
}

fn lookup(handle: jlong) -> Option<Arc<Handle>> {
    REGISTRY.lock().ok()?.sessions.get(&handle).cloned()
}

fn start(secret: SecretKey, relay: RelayUrl, relay_only: bool) -> Result<jlong> {
    start_with_builder(secret, relay, relay_only, |builder| builder)
}

fn start_with_builder(
    secret: SecretKey,
    relay: RelayUrl,
    relay_only: bool,
    configure: impl FnOnce(Builder) -> Builder + Send + 'static,
) -> Result<jlong> {
    let runtime = RUNTIME
        .as_ref()
        .map_err(|_| anyhow::anyhow!("无法启动原生网络运行时"))?;
    let local = secret.public();
    let (requests, queue) = mpsc::channel(REQUEST_CAPACITY);
    let (events, receiver) = mpsc::channel(EVENT_CAPACITY);
    // The session-level terminal error can be delivered even if Kotlin has not drained events.
    let error = events
        .clone()
        .try_reserve_owned()
        .map_err(|_| anyhow::anyhow!("无法创建联机会话"))?;
    let session = Arc::new(Session {
        local,
        cancel: CancellationToken::new(),
        ready: AtomicBool::new(false),
        requests,
        pending: Mutex::default(),
        events: Mutex::new(receiver),
    });
    let id = NEXT_SESSION.fetch_add(1, Ordering::Relaxed);
    let (shutdown, stopped) = shutdown_signal::channel();
    let binding = {
        let mut registry = REGISTRY
            .lock()
            .map_err(|_| anyhow::anyhow!("无法创建联机会话"))?;
        ensure!(
            !registry.sessions.values().any(|handle| {
                handle.session.local == local && !handle.session.requests.is_closed()
            }),
            "本机已有正在运行的联机会话"
        );
        registry
            .bindings
            .retain(|_, binding| binding.strong_count() != 0);
        let binding = registry
            .bindings
            .get(&local)
            .and_then(Weak::upgrade)
            .unwrap_or_else(|| {
                let binding = Arc::new(AsyncMutex::new(()));
                registry.bindings.insert(local, Arc::downgrade(&binding));
                binding
            });
        registry.sessions.insert(
            id,
            Arc::new(Handle {
                session: session.clone(),
                events: events.downgrade(),
                stopped: Mutex::new(stopped),
            }),
        );
        binding
    };
    runtime.spawn(async move {
        // Dropping the last sender signals closePlay, including on early return.
        let _shutdown = shutdown;
        let _guard = tokio::select! {
            biased;
            _ = session.cancel.cancelled() => return,
            guard = binding.lock() => guard,
        };
        if let Err(message) = run(
            secret, relay, relay_only, &session, queue, events, configure,
        )
        .await
            && !session.cancel.is_cancelled()
        {
            error.send(Event::Error { message });
        }
    });
    Ok(id)
}

async fn run(
    secret: SecretKey,
    relay: RelayUrl,
    relay_only: bool,
    session: &Arc<Session>,
    mut queue: mpsc::Receiver<Request>,
    events: mpsc::Sender<Event>,
    configure: impl FnOnce(Builder) -> Builder,
) -> std::result::Result<(), &'static str> {
    let quic = QuicTransportConfig::builder()
        .max_concurrent_bidi_streams(1u32.into())
        .max_concurrent_uni_streams(0u32.into())
        .stream_receive_window((2 * MAX_BODY as u32).into())
        .build();
    let builder = configure(Endpoint::builder(presets::Minimal))
        .secret_key(secret)
        .alpns(vec![ALPN.to_vec()])
        .transport_config(quic)
        .relay_mode(RelayMode::Custom([relay.clone()].into_iter().collect()));
    let builder = if relay_only {
        builder.clear_ip_transports()
    } else {
        builder
    };
    let endpoint = tokio::select! {
        biased;
        _ = session.cancel.cancelled() => return Ok(()),
        result = builder.bind() => result.map_err(|_| "无法启动联机端点")?,
    };

    let mut incoming = JoinSet::new();
    let mut outgoing = JoinSet::new();
    let work = async {
        timeout(ONLINE_TIMEOUT, endpoint.online())
            .await
            .map_err(|_| "联机中继连接超时，请检查网络和 HTTPS 地址")?;
        session.ready.store(true, Ordering::Release);
        events
            .try_send(Event::Ready {
                peer: endpoint.id().to_string(),
            })
            .map_err(|_| "无法发送联机就绪事件")?;

        loop {
            tokio::select! {
                accepted = endpoint.accept() => {
                    let Some(accepted) = accepted else { return Err("联机端点已关闭"); };
                    if incoming.len() >= MAX_INBOUND {
                        accepted.refuse();
                    } else {
                        let session = session.clone();
                        let events = events.clone();
                        incoming.spawn(async move {
                            let _ = timeout(EXCHANGE_TIMEOUT, receive(accepted, session, events)).await;
                        });
                    }
                }
                request = queue.recv(), if outgoing.len() < MAX_OUTBOUND => {
                    let Some(request) = request else { return Ok(()); };
                    let endpoint = endpoint.clone();
                    let relay = relay.clone();
                    outgoing.spawn(async move { deliver(endpoint, relay, request).await; });
                }
                _ = incoming.join_next(), if !incoming.is_empty() => {},
                _ = outgoing.join_next(), if !outgoing.is_empty() => {},
            }
        }
    };
    let result = tokio::select! {
        biased;
        _ = session.cancel.cancelled() => Ok(()),
        result = work => result,
    };
    session.ready.store(false, Ordering::Release);
    queue.close();
    incoming.shutdown().await;
    outgoing.shutdown().await;
    endpoint.close().await;
    result
}

fn valid_body(body: &str) -> bool {
    body.len() <= MAX_BODY && serde_json::from_str::<serde_json::Value>(body).is_ok()
}

struct PendingReply<'a> {
    entries: &'a Pending,
    inbound: jlong,
}

impl Drop for PendingReply<'_> {
    fn drop(&mut self) {
        if let Ok(mut entries) = self.entries.lock() {
            entries.remove(&self.inbound);
        }
    }
}

async fn receive(
    incoming: Incoming,
    session: Arc<Session>,
    events: mpsc::Sender<Event>,
) -> Result<()> {
    let conn = incoming.await?;
    let peer = conn.remote_id();
    ensure!(peer != session.local);
    let (mut send, mut recv) = conn.accept_bi().await?;
    let body = String::from_utf8(recv.read_to_end(MAX_BODY).await?)?;
    ensure!(valid_body(&body));
    let inbound = NEXT_INBOUND.fetch_add(1, Ordering::Relaxed);
    let (reply, response) = oneshot::channel();
    session
        .pending
        .lock()
        .map_err(|_| anyhow::anyhow!("reply registry unavailable"))?
        .insert(inbound, reply);
    let _pending = PendingReply {
        entries: &session.pending,
        inbound,
    };
    events.try_send(Event::Incoming {
        peer: peer.to_string(),
        inbound,
        body,
    })?;
    let response = tokio::select! {
        _ = conn.closed() => bail!("peer closed the connection"),
        response = response => response?,
    };
    send.write_all(response.as_bytes()).await?;
    send.finish()?;
    ensure!(send.stopped().await?.is_none());
    // The requester closes after it has read the response. Closing here on
    // QUIC acknowledgement alone could discard data its app has yet to read.
    conn.closed().await;
    Ok(())
}

async fn deliver(endpoint: Endpoint, relay: RelayUrl, request: Request) {
    let Request {
        peer,
        id,
        body,
        deadline,
        result,
    } = request;
    let exchange = async {
        let address = EndpointAddr::from_parts(peer, [TransportAddr::Relay(relay)]);
        let conn = endpoint.connect(address, ALPN).await?;
        let (mut send, mut recv) = conn.open_bi().await?;
        send.write_all(body.as_bytes()).await?;
        send.finish()?;
        let body = String::from_utf8(recv.read_to_end(MAX_BODY).await?)?;
        ensure!(valid_body(&body));
        ensure!(send.stopped().await?.is_none());
        conn.close(0u32.into(), b"");
        Ok::<_, anyhow::Error>(body)
    };
    let event = match timeout_at(deadline, exchange).await {
        Ok(Ok(body)) => Event::Reply { id, body },
        _ => Event::Unreachable { id },
    };
    result.send(event);
}

// Modified UTF-8 returned by JNI can use up to 2x the equivalent standard
// UTF-8 size. Avoid allocating a Rust String for a clearly oversized input.
fn bounded_text(env: &mut JNIEnv, value: &JString, limit: usize) -> Option<String> {
    let raw = env.get_string(value).ok()?;
    if raw.to_bytes().len() > 2 * limit {
        return None;
    }
    let text: String = raw.into();
    (text.len() <= limit).then_some(text)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_startPlay(
    mut env: JNIEnv,
    _class: JClass,
    key: JByteArray,
    relay: JString,
    relay_only: jboolean,
) -> jlong {
    let result = (|| {
        let relay =
            bounded_text(&mut env, &relay, 2048).ok_or_else(|| anyhow::anyhow!("中继地址无效"))?;
        start(
            identity(&env, &key)?,
            parse_relay(relay.trim())?,
            relay_only != 0,
        )
    })();
    report_start(&mut env, result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_playRequest(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    peer: JString,
    id: JString,
    body: JString,
) -> jboolean {
    let sent = (|| {
        let handle = lookup(handle)?;
        let events = handle.events.upgrade()?;
        let peer = bounded_text(&mut env, &peer, MAX_ID)?;
        let id = bounded_text(&mut env, &id, MAX_ID)?;
        let body = bounded_text(&mut env, &body, MAX_BODY)?;
        Some(handle.session.request(&events, &peer, id, body))
    })();
    u8::from(sent.unwrap_or(false))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_playReply(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    inbound: jlong,
    body: JString,
) -> jboolean {
    let sent = (|| {
        let handle = lookup(handle)?;
        let body = bounded_text(&mut env, &body, MAX_BODY)?;
        Some(handle.session.reply(inbound, body))
    })();
    u8::from(sent.unwrap_or(false))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_nextPlayEvent(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let value = (|| {
        let handle = lookup(handle)?;
        let session = &handle.session;
        let result = session.events.lock().ok()?.try_recv();
        if session.cancel.is_cancelled() {
            return None;
        }
        match result {
            Ok(event) => serde_json::to_string(&event).ok(),
            Err(mpsc::error::TryRecvError::Empty) => Some(String::new()),
            Err(mpsc::error::TryRecvError::Disconnected) => None,
        }
    })();
    value
        .and_then(|text| env.new_string(text).ok())
        .map_or(std::ptr::null_mut(), JString::into_raw)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_closePlay(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    close(handle);
}

fn close(id: jlong) {
    let handle = REGISTRY.lock().ok().and_then(|mut registry| {
        let handle = registry.sessions.remove(&id)?;
        handle.session.cancel.cancel();
        Some(handle)
    });
    // The handle has already been removed and no JNI call can use it now.
    // Give the old endpoint time to release its relay before legacy diagnostics
    // reuse the identity. Never hold the registry lock while waiting.
    if let Some(handle) = handle
        && let Ok(stopped) = handle.stopped.lock()
    {
        let _ = stopped.recv_timeout(CLOSE_WAIT);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iroh_relay::{
        server::{CertConfig, RelayConfig, Server, ServerConfig, TlsConfig},
        tls::CaTlsConfig,
    };
    use rcgen::CertifiedKey;
    use rustls::pki_types::PrivatePkcs8KeyDer;

    async fn local_relay() -> Result<(Server, RelayUrl, CaTlsConfig)> {
        let CertifiedKey { cert, signing_key } =
            rcgen::generate_simple_self_signed(vec!["127.0.0.1".into()])?;
        let cert = cert.der().clone();
        #[allow(deprecated)]
        let provider = rustls::crypto::ring::default_provider();
        let server_config = rustls::ServerConfig::builder_with_provider(provider.into())
            .with_safe_default_protocol_versions()?
            .with_no_client_auth()
            .with_single_cert(
                vec![cert.clone()],
                PrivatePkcs8KeyDer::from(signing_key.serialize_der()).into(),
            )?;
        let loopback = ([127, 0, 0, 1], 0);
        let mut relay = RelayConfig::new(loopback);
        relay.tls = Some(TlsConfig::new(
            loopback,
            CertConfig::Manual { server_config },
        ));
        let mut cfg = ServerConfig::default();
        cfg.relay = Some(relay);
        let server = Server::spawn(cfg).await?;
        let address = server
            .https_addr()
            .ok_or_else(|| anyhow::anyhow!("no TLS relay"))?;
        Ok((
            server,
            parse_relay(&format!("https://{address}"))?,
            CaTlsConfig::custom_roots(vec![cert]),
        ))
    }

    struct TestHandle(jlong);

    impl TestHandle {
        fn handle(&self) -> Arc<Handle> {
            lookup(self.0).expect("live session")
        }

        async fn next_event(&self) -> Result<Event> {
            let handle = self.handle();
            timeout(Duration::from_secs(10), async {
                loop {
                    let result = handle.session.events.lock().unwrap().try_recv();
                    match result {
                        Ok(Event::Error { message }) => bail!("{message}"),
                        Ok(event) => return Ok(event),
                        Err(mpsc::error::TryRecvError::Disconnected) => bail!("session closed"),
                        Err(mpsc::error::TryRecvError::Empty) => {
                            tokio::time::sleep(Duration::from_millis(5)).await;
                        }
                    }
                }
            })
            .await?
        }

        fn request(&self, peer: &str, id: &str, body: &str) -> bool {
            let handle = self.handle();
            let events = handle.events.upgrade().expect("event sender");
            handle
                .session
                .request(&events, peer, id.into(), body.into())
        }

        fn reply(&self, inbound: jlong, body: &str) -> bool {
            self.handle().session.reply(inbound, body.into())
        }
    }

    impl Drop for TestHandle {
        fn drop(&mut self) {
            close(self.0);
        }
    }

    #[tokio::test]
    async fn authenticated_exchange_and_rebind_via_local_tls_relay() -> Result<()> {
        let (server, relay, roots) = local_relay().await?;
        let start = |owner: u8| {
            let roots = roots.clone();
            start_with_builder(
                SecretKey::from_bytes(&[owner; 32]),
                relay.clone(),
                true,
                move |b| b.ca_tls_config(roots),
            )
            .map(TestHandle)
        };
        let a = start(21)?;
        let b = start(22)?;
        let Event::Ready { peer: a_id } = a.next_event().await? else {
            bail!("missing ready for caller")
        };
        let Event::Ready { peer: b_id } = b.next_event().await? else {
            bail!("missing ready for receiver")
        };
        assert_eq!(a_id, SecretKey::from_bytes(&[21; 32]).public().to_string());
        assert_eq!(b_id, SecretKey::from_bytes(&[22; 32]).public().to_string());
        assert!(
            start(22).is_err(),
            "duplicate identity must not steal the relay binding"
        );
        assert!(!a.request("not-a-key", "invalid", "{}"));
        assert!(!a.request(&a_id, "self", "{}"));
        assert!(!a.request(&b_id, "invalid-json", "<not JSON>"));
        assert!(!a.request(&b_id, "oversize", &format!("\"{}\"", "a".repeat(MAX_BODY))));

        async fn exchange(a: &TestHandle, b: &TestHandle, a_id: &str, b_id: &str) -> Result<()> {
            let request = r#"{"text":"你好 🧩"}"#;
            let response = format!("\"{}\"", "r".repeat(MAX_BODY - 2));
            assert!(a.request(b_id, "local-id", request));
            let Event::Incoming {
                peer,
                inbound,
                body,
            } = b.next_event().await?
            else {
                bail!("missing incoming")
            };
            assert_eq!(peer, a_id);
            assert_eq!(body, request);
            assert!(!a.reply(inbound, "{}"), "wrong handle cannot reply");
            assert!(!b.reply(inbound, "not JSON"));
            assert!(b.reply(inbound, &response));
            assert!(!b.reply(inbound, "{}"), "inbound handle is one-shot");
            let Event::Reply { id, body } = a.next_event().await? else {
                bail!("missing reply")
            };
            assert_eq!(id, "local-id");
            assert_eq!(body, response);
            Ok(())
        }

        exchange(&a, &b, &a_id, &b_id).await?;
        let old_handle = b.0;
        drop(b);
        assert!(lookup(old_handle).is_none());
        let b = start(22)?;
        assert!(matches!(b.next_event().await?, Event::Ready { peer } if peer == b_id));
        exchange(&a, &b, &a_id, &b_id).await?;

        let offline = SecretKey::from_bytes(&[23; 32]).public().to_string();
        assert!(a.request(&offline, "offline", "{}"));
        assert!(matches!(a.next_event().await?, Event::Unreachable { id } if id == "offline"));
        drop((a, b));
        server.shutdown().await?;
        Ok(())
    }
}
