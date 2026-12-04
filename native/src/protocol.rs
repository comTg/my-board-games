use anyhow::{Context, Result, ensure};
use base64::{Engine as _, engine::general_purpose::URL_SAFE_NO_PAD};
use iroh::{PublicKey, RelayUrl};
use serde::{Deserialize, Serialize};
use subtle::ConstantTimeEq as _;
use url::Url;

pub const ALPN: &[u8] = b"my-board-games/1";
pub const MAX_MESSAGE: usize = 1024;
pub const MAX_FRAME: usize = 8192;
const MAX_RELAY: usize = 512;
const MAX_INVITE: usize = 2048;
const INVITE_PREFIX: &str = "MBG1.";
const VERSION: u8 = 1;

pub fn parse_relay(input: &str) -> Result<RelayUrl> {
    ensure!(input.len() <= MAX_RELAY, "中继地址太长");
    let url = Url::parse(input).context("中继地址无效")?;
    ensure!(
        url.scheme() == "https"
            && url.host().is_some()
            && url.username().is_empty()
            && url.password().is_none()
            && url.path() == "/"
            && url.query().is_none()
            && url.fragment().is_none(),
        "请输入 HTTPS 中继根地址（不含路径、账号、参数或片段）"
    );
    Ok(url.into())
}

#[derive(Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Invitation {
    version: u8,
    host: String,
    room: [u8; 16],
    token: [u8; 32],
    relay: String,
}

impl Invitation {
    pub fn new(host: PublicKey, relay: &RelayUrl) -> Result<Self> {
        let mut room = [0; 16];
        let mut token = [0; 32];
        getrandom::fill(&mut room).map_err(|_| anyhow::anyhow!("无法生成房间 ID"))?;
        getrandom::fill(&mut token).map_err(|_| anyhow::anyhow!("无法生成邀请令牌"))?;
        Ok(Self {
            version: VERSION,
            host: host.to_string(),
            room,
            token,
            relay: relay.to_string(),
        })
    }

    pub fn encode(&self) -> Result<String> {
        Ok(format!(
            "{INVITE_PREFIX}{}",
            URL_SAFE_NO_PAD.encode(serde_json::to_vec(self)?)
        ))
    }

    pub fn decode(code: &str) -> Result<Self> {
        ensure!(code.len() <= MAX_INVITE, "邀请码太长");
        let payload = code
            .strip_prefix(INVITE_PREFIX)
            .context("邀请码格式或版本不正确")?;
        let json = URL_SAFE_NO_PAD.decode(payload).context("邀请码编码无效")?;
        let invite: Self = serde_json::from_slice(&json).context("邀请码内容无效")?;
        ensure!(invite.version == VERSION, "邀请码版本不受支持");
        Ok(invite)
    }

    pub fn host(&self) -> Result<PublicKey> {
        self.host.parse().context("邀请码中的房主身份无效")
    }

    pub fn relay(&self) -> Result<RelayUrl> {
        parse_relay(&self.relay).context("邀请码中的中继地址无效")
    }

    pub fn request(&self, message: String) -> Result<Request> {
        validate_message(&message)?;
        Ok(Request {
            room: self.room,
            token: self.token,
            message,
        })
    }

    pub fn accepts(&self, request: &Request) -> bool {
        request.room == self.room
            && bool::from(request.token.ct_eq(&self.token))
            && validate_message(&request.message).is_ok()
    }
}

#[derive(Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Request {
    room: [u8; 16],
    token: [u8; 32],
    pub message: String,
}

fn validate_message(message: &str) -> Result<()> {
    ensure!(!message.trim().is_empty(), "请输入回显消息");
    ensure!(message.len() <= MAX_MESSAGE, "回显消息最多 1024 字节");
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use iroh::SecretKey;

    #[test]
    fn invitation_round_trip_and_authentication() -> Result<()> {
        let host = SecretKey::from_bytes(&[11; 32]).public();
        let relay = parse_relay("https://example.org:8443")?;
        let original = Invitation::new(host, &relay)?;
        let decoded = Invitation::decode(&original.encode()?)?;
        assert_eq!(decoded.host()?, host);
        assert_eq!(decoded.relay()?, relay);
        let mut request = decoded.request("你好 ♟️".into())?;
        assert!(original.accepts(&request));
        request.room[0] ^= 1;
        assert!(!original.accepts(&request));
        request.room[0] ^= 1;
        request.token[31] ^= 1;
        assert!(!original.accepts(&request));
        Ok(())
    }

    #[test]
    fn rejects_bad_inputs_and_counts_utf8_bytes() {
        assert!(Invitation::decode("MBG1.invalid").is_err());
        assert!(Invitation::decode("MBG2.invalid").is_err());
        assert!(Invitation::decode(&"x".repeat(MAX_INVITE + 1)).is_err());
        for invalid in [
            "http://example.org",
            "https://u@example.org",
            "https://example.org/a",
            "https://example.org/?a=1",
        ] {
            assert!(parse_relay(invalid).is_err());
        }
        assert!(validate_message(&"好".repeat(341)).is_ok());
        assert!(validate_message(&"好".repeat(342)).is_err());
        assert!(validate_message("   ").is_err());
    }
}
