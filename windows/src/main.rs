use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::fs;
use std::io::{self, IsTerminal};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::thread;
use std::time::Duration;
use subtle::ConstantTimeEq;
use tiny_http::{Header, Method, Request, Response, Server};

mod power;

const LOCAL_PORT: u16 = 28765;
const HTTPS_PORT: u16 = 8443;
const PROXY_TARGET: &str = "http://127.0.0.1:28765";

type Result<T> = std::result::Result<T, Box<dyn std::error::Error + Send + Sync>>;

#[derive(Serialize, Deserialize)]
struct Config {
    hostname: String,
    login: String,
    token: String,
}

impl Config {
    fn url(&self) -> String {
        format!("https://{}:{}", self.hostname, HTTPS_PORT)
    }

    fn validate(&self) -> Result<()> {
        if !self.hostname.ends_with(".ts.net")
            || !self
                .hostname
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'-')
            || self.login.is_empty()
            || self.token.len() != 64
            || !self.token.bytes().all(|b| b.is_ascii_hexdigit())
        {
            return Err("Invalid pairing configuration. Run setup again.".into());
        }
        Ok(())
    }
}

#[derive(Debug, Copy, Clone, PartialEq, Eq)]
enum Action {
    Shutdown,
    Restart,
    Sleep,
}

#[derive(Debug, Copy, Clone, PartialEq, Eq)]
enum Route {
    Status,
    Power(Action),
}

fn route(method: &Method, url: &str) -> Option<Route> {
    match (method, url) {
        (&Method::Get, "/v1/status") => Some(Route::Status),
        (&Method::Post, "/v1/shutdown") => Some(Route::Power(Action::Shutdown)),
        (&Method::Post, "/v1/restart") => Some(Route::Power(Action::Restart)),
        (&Method::Post, "/v1/sleep") => Some(Route::Power(Action::Sleep)),
        _ => None,
    }
}

fn authorized(config: &Config, login: Option<&str>, authorization: Option<&str>) -> bool {
    let Some(login) = login else { return false };
    let Some(secret) = authorization.and_then(|value| value.strip_prefix("Bearer ")) else {
        return false;
    };
    login == config.login
        && secret.len() == config.token.len()
        && bool::from(secret.as_bytes().ct_eq(config.token.as_bytes()))
}

fn unique_header<'a>(request: &'a Request, name: &'static str) -> Option<&'a str> {
    let mut values = request
        .headers()
        .iter()
        .filter(|header| header.field.equiv(name));
    let value = values.next()?.value.as_str();
    if values.next().is_some() {
        return None;
    }
    Some(value)
}

fn config_path() -> Result<PathBuf> {
    let base = std::env::var_os("LOCALAPPDATA").ok_or("LOCALAPPDATA is missing")?;
    Ok(PathBuf::from(base).join("PowerLink").join("pairing.json"))
}

fn read_config(path: &Path) -> Result<Config> {
    let config: Config = serde_json::from_slice(&fs::read(path)?)?;
    config.validate()?;
    Ok(config)
}

fn new_token() -> Result<String> {
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes).map_err(|error| io::Error::other(error.to_string()))?;
    Ok(bytes.iter().map(|byte| format!("{byte:02x}")).collect())
}

fn save_config(path: &Path, config: &Config) -> Result<()> {
    let directory = path.parent().ok_or("Invalid config path")?;
    fs::create_dir_all(directory)?;
    let temporary = directory.join("pairing.tmp");
    fs::write(&temporary, serde_json::to_vec_pretty(config)?)?;
    fs::rename(temporary, path)?;
    Ok(())
}

fn tailscale() -> Result<PathBuf> {
    let path = PathBuf::from(std::env::var_os("ProgramFiles").ok_or("ProgramFiles is missing")?)
        .join("Tailscale")
        .join("tailscale.exe");
    if !path.is_file() {
        return Err("Install Tailscale for Windows first.".into());
    }
    Ok(path)
}

fn tailscale_json(arguments: &[&str]) -> Result<Value> {
    let output = Command::new(tailscale()?).args(arguments).output()?;
    if !output.status.success() {
        return Err(format!(
            "Tailscale {} failed. Check that Tailscale is connected.",
            arguments.join(" ")
        )
        .into());
    }
    let content = String::from_utf8_lossy(&output.stdout);
    if content.trim().is_empty() {
        return Ok(Value::Null);
    }
    Ok(serde_json::from_str(&content)?)
}

fn pairing_identity(status: &Value) -> Result<(String, String)> {
    if status["BackendState"].as_str() != Some("Running") {
        return Err("Log in to Tailscale and connect this PC first.".into());
    }
    let hostname = status["Self"]["DNSName"]
        .as_str()
        .ok_or("Tailscale MagicDNS hostname is missing.")?
        .trim_end_matches('.')
        .to_ascii_lowercase();
    let owner = status["Self"]["UserID"]
        .as_u64()
        .ok_or("Tailscale owner is missing.")?;
    let login = status["User"][owner.to_string()]["LoginName"]
        .as_str()
        .filter(|login| !login.is_empty())
        .ok_or("Use a personal Tailscale device owned by your account.")?
        .to_owned();
    Ok((hostname, login))
}

fn serve_matches(status: &Value, hostname: &str) -> bool {
    let host = format!("{hostname}:{HTTPS_PORT}");
    status["Web"][&host]["Handlers"]["/"]["Proxy"].as_str() == Some(PROXY_TARGET)
        && status["AllowFunnel"][&host].as_bool() != Some(true)
        && status["TCP"][HTTPS_PORT.to_string()]["HTTPS"].as_bool() == Some(true)
}

fn setup(path: &Path, rotate: bool) -> Result<()> {
    let (hostname, login) = pairing_identity(&tailscale_json(&["status", "--json"])?)?;
    let config = match read_config(path) {
        Ok(previous) if !rotate && previous.hostname == hostname && previous.login == login => {
            previous
        }
        _ => Config {
            hostname,
            login,
            token: new_token()?,
        },
    };
    config.validate()?;

    let status = tailscale_json(&["serve", "status", "--json"])?;
    let port_in_use = !status["TCP"][HTTPS_PORT.to_string()].is_null();
    if port_in_use && !serve_matches(&status, &config.hostname) {
        return Err("Tailscale already uses port 8443. Resolve that conflict before setup.".into());
    }
    if !serve_matches(&status, &config.hostname) {
        let result = Command::new(tailscale()?)
            .args(["serve", "--bg", "--https=8443", PROXY_TARGET])
            .status()?;
        if !result.success() {
            return Err(
                "Tailscale Serve setup failed. Run setup in an administrator terminal.".into(),
            );
        }
        if !serve_matches(
            &tailscale_json(&["serve", "status", "--json"])?,
            &config.hostname,
        ) {
            return Err(
                "Tailscale HTTPS is not ready. Follow its consent link and rerun setup.".into(),
            );
        }
    }

    save_config(path, &config)?;
    show_pairing(&config);
    println!("Now run PowerLink.exe as your normal Windows user to start listening.");
    Ok(())
}

fn show_pairing(config: &Config) {
    println!("PowerLink pairing");
    println!("Address: {}", config.url());
    println!("Pairing code: {}", config.token);
    println!("Enter these values in the PowerLink Android app.");
    println!("Keep the pairing code private.");
}

fn respond(request: Request, code: u16, text: &'static str) -> bool {
    let response = Response::from_string(text)
        .with_status_code(code)
        .with_header(Header::from_bytes("Content-Type", "text/plain; charset=utf-8").unwrap())
        .with_header(Header::from_bytes("Cache-Control", "no-store").unwrap());
    request.respond(response).is_ok()
}

fn handle_request(request: Request, config: &Config) -> Option<Action> {
    if !authorized(
        config,
        unique_header(&request, "Tailscale-User-Login"),
        unique_header(&request, "Authorization"),
    ) {
        respond(request, 403, "forbidden");
        return None;
    }
    if request.body_length().is_some_and(|length| length != 0)
        || unique_header(&request, "Transfer-Encoding").is_some()
    {
        respond(request, 400, "unexpected body");
        return None;
    }
    match route(request.method(), request.url()) {
        Some(Route::Status) => {
            respond(request, 200, "PowerLink/1 ready");
            None
        }
        Some(Route::Power(action)) => {
            if respond(request, 202, "PowerLink/1 accepted") {
                Some(action)
            } else {
                None
            }
        }
        None => {
            respond(request, 404, "not found");
            None
        }
    }
}

fn run(config: Config) -> Result<()> {
    // HTTPS is terminated by Tailscale Serve. The backend is local-only.
    // Starting before the Tailscale client connects is safe; the backend
    // remains local, and each request still requires the paired identity.
    let server = Server::http(("127.0.0.1", LOCAL_PORT))?;
    power::check_privilege()?;
    println!("PowerLink is ready at {}", config.url());
    println!("Keep this window open. Ctrl+C stops the listener.");
    for request in server.incoming_requests() {
        if let Some(action) = handle_request(request, &config) {
            println!("Authorized power action: {action:?}");
            // Let the phone receive the acknowledgement before suspending.
            thread::sleep(Duration::from_secs(1));
            if let Err(error) = power::perform(action) {
                eprintln!("Windows rejected {action:?}: {error}");
            }
        }
    }
    Ok(())
}

fn main_result() -> Result<()> {
    let path = config_path()?;
    match std::env::args().nth(1).as_deref() {
        Some("setup") => setup(&path, false),
        Some("rotate") => setup(&path, true),
        Some("pairing") => {
            show_pairing(&read_config(&path)?);
            Ok(())
        }
        Some("check") => {
            power::check_privilege()?;
            println!("Windows power privilege is available.");
            let (hostname, _) = pairing_identity(&tailscale_json(&["status", "--json"])?)?;
            println!("Tailscale connected: {hostname}");
            Ok(())
        }
        Some("run") | None => {
            let config = read_config(&path).map_err(|_| "Run PowerLink.exe setup first.")?;
            run(config)
        }
        _ => Err("Usage: PowerLink.exe [setup|pairing|rotate|check|run]".into()),
    }
}

fn main() {
    if let Err(error) = main_result() {
        eprintln!("PowerLink: {error}");
        if io::stdin().is_terminal() && std::env::args().len() == 1 {
            eprintln!("Press Enter to close.");
            let _ = io::stdin().read_line(&mut String::new());
        }
        std::process::exit(1);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn authentication_requires_both_credentials() {
        let config = Config {
            hostname: "unit.example.ts.net".into(),
            login: "owner@example.test".into(),
            token: "a".repeat(64),
        };
        let header = format!("Bearer {}", config.token);
        assert!(authorized(&config, Some(&config.login), Some(&header)));
        assert!(!authorized(&config, None, Some(&header)));
        assert!(!authorized(
            &config,
            Some("other@example.test"),
            Some(&header)
        ));
        assert!(!authorized(
            &config,
            Some(&config.login),
            Some("Bearer wrong")
        ));
        assert!(!authorized(&config, Some(&config.login), None));
    }

    #[test]
    fn only_fixed_methods_and_paths_are_routed() {
        assert_eq!(route(&Method::Get, "/v1/status"), Some(Route::Status));
        assert_eq!(
            route(&Method::Post, "/v1/shutdown"),
            Some(Route::Power(Action::Shutdown))
        );
        assert_eq!(
            route(&Method::Post, "/v1/restart"),
            Some(Route::Power(Action::Restart))
        );
        assert_eq!(
            route(&Method::Post, "/v1/sleep"),
            Some(Route::Power(Action::Sleep))
        );
        assert_eq!(route(&Method::Get, "/v1/shutdown"), None);
        assert_eq!(route(&Method::Post, "/v1/shutdown?force=1"), None);
        assert_eq!(route(&Method::Post, "/anything"), None);
    }

    #[test]
    fn token_has_256_bits_and_is_unique() {
        let first = new_token().unwrap();
        let second = new_token().unwrap();
        assert_eq!(first.len(), 64);
        assert_ne!(first, second);
    }

    #[test]
    fn serve_rejects_public_funnel() {
        let data = serde_json::json!({
            "TCP": {"8443": {"HTTPS": true}},
            "Web": {"test.example.ts.net:8443": {"Handlers": {"/": {"Proxy": PROXY_TARGET}}}}
        });
        assert!(serve_matches(&data, "test.example.ts.net"));
        let mut public = data;
        public["AllowFunnel"] = serde_json::json!({"test.example.ts.net:8443": true});
        assert!(!serve_matches(&public, "test.example.ts.net"));
    }

    #[test]
    fn loopback_http_dispatch_does_not_execute_power_actions() {
        use std::io::{Read, Write};
        use std::net::TcpStream;

        let config = Config {
            hostname: "test.example.ts.net".into(),
            login: "test@example.test".into(),
            token: "b".repeat(64),
        };
        let server = Server::http("127.0.0.1:0").unwrap();
        let address = server.server_addr().to_ip().unwrap();
        let test_cases = [
            ("GET", "status", true, 200, None),
            ("POST", "shutdown", true, 202, Some(Action::Shutdown)),
            ("POST", "restart", true, 202, Some(Action::Restart)),
            ("POST", "sleep", true, 202, Some(Action::Sleep)),
            ("POST", "sleep", false, 403, None),
            ("GET", "shutdown", true, 404, None),
        ];
        let expected = test_cases.map(|(_, _, _, _, action)| action);
        let token = config.token.clone();
        let handler = thread::spawn(move || {
            let mut observed = Vec::new();
            for _ in test_cases {
                let request = server
                    .recv_timeout(Duration::from_secs(5))
                    .unwrap()
                    .unwrap();
                observed.push(handle_request(request, &config));
            }
            observed
        });
        for (method, path, authorized, code, _) in test_cases {
            let mut client = TcpStream::connect(address).unwrap();
            client
                .set_read_timeout(Some(Duration::from_secs(5)))
                .unwrap();
            let key = if authorized { token.as_str() } else { "wrong" };
            write!(client, "{method} /v1/{path} HTTP/1.1\r\nHost: localhost\r\nTailscale-User-Login: test@example.test\r\nAuthorization: Bearer {key}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").unwrap();
            let mut response = String::new();
            client.read_to_string(&mut response).unwrap();
            assert!(
                response.starts_with(&format!("HTTP/1.1 {code}")),
                "{response}"
            );
        }
        assert_eq!(handler.join().unwrap(), expected);
    }
}
