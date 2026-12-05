mod friends;
mod play;
mod protocol;
mod transport;

use std::{
    collections::HashMap,
    sync::{
        Arc, LazyLock, Mutex,
        atomic::{AtomicI64, Ordering},
        mpsc::{self, Receiver, RecvTimeoutError},
    },
    time::Duration,
};

use anyhow::{Context, Result};
use iroh::SecretKey;
use jni::{
    JNIEnv,
    objects::{JByteArray, JClass, JString},
    sys::{jboolean, jlong, jstring},
};
use tokio::{runtime::Runtime, sync::mpsc as commands};
use tokio_util::sync::CancellationToken;
use zeroize::Zeroizing;

use transport::{Event, Operation};

struct Session {
    cancel: CancellationToken,
    events: Mutex<Receiver<Event>>,
    invite: Option<commands::Sender<()>>,
}

static NEXT_ID: AtomicI64 = AtomicI64::new(1);
static SESSIONS: LazyLock<Mutex<HashMap<jlong, Arc<Session>>>> = LazyLock::new(Mutex::default);
static RUNTIME: LazyLock<std::io::Result<Runtime>> = LazyLock::new(Runtime::new);

fn start(
    secret: SecretKey,
    op: Operation,
    relay_only: bool,
    invite: Option<commands::Sender<()>>,
) -> Result<jlong> {
    let rt = RUNTIME
        .as_ref()
        .map_err(|_| anyhow::anyhow!("无法启动原生网络运行时"))?;
    let (send, recv) = mpsc::channel();
    let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
    let cancel = CancellationToken::new();
    let session = Arc::new(Session {
        cancel: cancel.clone(),
        events: Mutex::new(recv),
        invite,
    });
    SESSIONS
        .lock()
        .map_err(|_| anyhow::anyhow!("无法创建网络会话"))?
        .insert(id, session);
    rt.spawn(async move {
        let emit = |event| {
            let _ = send.send(event);
        };
        if let Err(err) = transport::run(secret, op, relay_only, cancel, emit).await {
            // Display only the operation's top-level context, never remote content or secrets.
            emit(Event::Error {
                message: err.to_string(),
            });
        }
    });
    Ok(id)
}

fn identity(env: &JNIEnv, key: &JByteArray) -> Result<SecretKey> {
    let raw = Zeroizing::new(env.convert_byte_array(key).context("无法读取设备身份")?);
    let bytes: &[u8; 32] = raw.as_slice().try_into().context("设备身份长度无效")?;
    Ok(SecretKey::from_bytes(bytes))
}

fn report_start(env: &mut JNIEnv, result: Result<jlong>) -> jlong {
    match result {
        Ok(id) => id,
        Err(err) => {
            let _ = env.throw_new("java/lang/IllegalStateException", err.to_string());
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_startHost(
    mut env: JNIEnv,
    _class: JClass,
    key: JByteArray,
    relay: JString,
    relay_only: jboolean,
) -> jlong {
    let result = (|| {
        let relay = env.get_string(&relay).context("无法读取中继地址")?.into();
        start(
            identity(&env, &key)?,
            Operation::Host { relay },
            relay_only != 0,
            None,
        )
    })();
    report_start(&mut env, result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_startJoin(
    mut env: JNIEnv,
    _class: JClass,
    key: JByteArray,
    relay: JString,
    invitation: JString,
    relay_only: jboolean,
    message: JString,
) -> jlong {
    let result = (|| {
        let relay = env.get_string(&relay).context("无法读取中继地址")?.into();
        let invitation = env
            .get_string(&invitation)
            .context("无法读取邀请码")?
            .into();
        let message = env.get_string(&message).context("无法读取回显消息")?.into();
        start(
            identity(&env, &key)?,
            Operation::Join {
                relay,
                invitation,
                message,
            },
            relay_only != 0,
            None,
        )
    })();
    report_start(&mut env, result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_startFriends(
    mut env: JNIEnv,
    _class: JClass,
    key: JByteArray,
    relay: JString,
    friend: JString,
    relay_only: jboolean,
) -> jlong {
    let result = (|| {
        let relay = env.get_string(&relay).context("无法读取中继地址")?.into();
        let friend = env.get_string(&friend).context("无法读取好友身份")?.into();
        let (send, recv) = commands::channel(1);
        start(
            identity(&env, &key)?,
            Operation::Friends {
                relay,
                friend,
                commands: recv,
            },
            relay_only != 0,
            Some(send),
        )
    })();
    report_start(&mut env, result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_inviteFriend(
    _env: JNIEnv,
    _class: JClass,
    id: jlong,
) -> jboolean {
    let sent = SESSIONS
        .lock()
        .ok()
        .and_then(|sessions| sessions.get(&id)?.invite.as_ref()?.try_send(()).ok());
    u8::from(sent.is_some())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_cancelSession(
    _env: JNIEnv,
    _class: JClass,
    id: jlong,
) {
    if let Ok(sessions) = SESSIONS.lock()
        && let Some(session) = sessions.get(&id)
    {
        session.cancel.cancel();
    }
}

// JNI reads at most one event. Empty string means idle; null means the worker is done.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_nextEvent(
    env: JNIEnv,
    _class: JClass,
    id: jlong,
) -> jstring {
    let value = (|| {
        let session = SESSIONS.lock().ok()?.get(&id)?.clone();
        let events = session.events.lock().ok()?;
        match events.recv_timeout(Duration::from_millis(250)) {
            Ok(event) => serde_json::to_string(&event).ok(),
            Err(RecvTimeoutError::Timeout) => Some(String::new()),
            Err(RecvTimeoutError::Disconnected) => None,
        }
    })();
    value
        .and_then(|text| env.new_string(text).ok())
        .map_or(std::ptr::null_mut(), JString::into_raw)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_boardgames_prototype_NativeTransport_closeSession(
    _env: JNIEnv,
    _class: JClass,
    id: jlong,
) {
    if let Ok(mut sessions) = SESSIONS.lock()
        && let Some(session) = sessions.remove(&id)
    {
        session.cancel.cancel();
    }
}
