//! Announce the server on the local network (REQ-NET-001), so the phone
//! apps find it at home without typing an address. The record points to
//! the external base URL (where the proxy answers), not to the listen
//! address, which is usually loopback only.

use anyhow::{Context, Result};

/// The DNS-SD service type the apps browse for.
pub const SERVICE: &str = "_lichtbild._tcp.local.";

/// The TXT records: where the app connects, the API version and ours.
pub fn txt(url: &str) -> Vec<(&'static str, String)> {
    vec![
        ("url", url.to_string()),
        ("api", crate::api::VERSION.to_string()),
        ("v", env!("CARGO_PKG_VERSION").to_string()),
    ]
}

/// The port the base URL is reached on (443 or 80 when it names none).
pub fn port_of(url: &str) -> Option<u16> {
    let u = openidconnect::url::Url::parse(url).ok()?;
    u.port_or_known_default()
}

/// A host name for the record from the instance name: letters, digits and
/// dashes, prefixed so it never takes the machine's own name.
pub fn host_label(name: &str) -> String {
    let mut s: String = name
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() {
                c.to_ascii_lowercase()
            } else {
                '-'
            }
        })
        .collect();
    s = s.trim_matches('-').to_string();
    s.truncate(40);
    if s.is_empty() {
        s = "server".into();
    }
    format!("lichtbild-{s}.local.")
}

/// Start announcing; the announcement lasts as long as the returned daemon.
pub fn announce(name: &str, url: &str) -> Result<mdns_sd::ServiceDaemon> {
    let port = port_of(url).context("LICHTBILD_PUBLIC_URL has no port")?;
    let daemon = mdns_sd::ServiceDaemon::new().context("mDNS")?;
    let info = mdns_sd::ServiceInfo::new(
        SERVICE,
        name,
        &host_label(name),
        "",
        port,
        txt(url).as_slice(),
    )
    .context("mDNS record")?
    .enable_addr_auto();
    daemon.register(info).context("mDNS register")?;
    Ok(daemon)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_record_points_to_the_public_url() {
        assert_eq!(port_of("https://photos.example/lichtbild"), Some(443));
        assert_eq!(port_of("http://photos.example:8080/x"), Some(8080));
        assert_eq!(port_of("not a url"), None);
        let t = txt("https://photos.example/lichtbild");
        assert_eq!(
            t[0],
            ("url", "https://photos.example/lichtbild".to_string())
        );
        assert_eq!(t[1], ("api", "1".to_string()));
        assert_eq!(host_label("Our Photos!"), "lichtbild-our-photos.local.");
        assert_eq!(host_label("***"), "lichtbild-server.local.");
    }
}
