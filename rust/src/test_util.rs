//! HTTP server mini buat integration test: mendukung Range request.

use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::Arc;
use std::thread;

/// Jalankan server di 127.0.0.1 dengan port acak. Return alamat host:port.
pub fn serve(routes: Vec<(String, Vec<u8>)>) -> String {
    let listener = TcpListener::bind("127.0.0.1:0").expect("bind test server");
    let addr = format!("127.0.0.1:{}", listener.local_addr().unwrap().port());
    let routes = Arc::new(routes);
    thread::spawn(move || {
        for stream in listener.incoming() {
            let Ok(mut stream) = stream else { continue };
            let routes = routes.clone();
            thread::spawn(move || handle(&mut stream, &routes));
        }
    });
    addr
}

fn handle(stream: &mut std::net::TcpStream, routes: &[(String, Vec<u8>)]) {
    let mut buf = [0u8; 8192];
    let n = match stream.read(&mut buf) {
        Ok(n) => n,
        Err(_) => return,
    };
    let request = String::from_utf8_lossy(&buf[..n]).to_string();
    let path = request.split_whitespace().nth(1).unwrap_or("/");
    let Some((_, data)) = routes.iter().find(|(p, _)| p == path) else {
        let _ = write!(
            stream,
            "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        );
        return;
    };

    let mut start = 0usize;
    let mut end = data.len().saturating_sub(1);
    let mut ranged = false;
    for line in request.lines() {
        let lower = line.to_lowercase();
        if let Some(spec) = lower.strip_prefix("range: bytes=") {
            let mut parts = spec.split('-');
            start = parts
                .next()
                .and_then(|s| s.trim().parse().ok())
                .unwrap_or(0);
            end = parts
                .next()
                .and_then(|s| s.trim().parse().ok())
                .unwrap_or(end)
                .min(end);
            ranged = true;
        }
    }
    if start > end || start >= data.len() {
        let _ = write!(
            stream,
            "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        );
        return;
    }

    let body = &data[start..=end];
    let status = if ranged { "206 Partial Content" } else { "200 OK" };
    let mut head = format!(
        "HTTP/1.1 {}\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\nConnection: close\r\n",
        status,
        body.len()
    );
    if ranged {
        head.push_str(&format!(
            "Content-Range: bytes {}-{}/{}\r\n",
            start,
            end,
            data.len()
        ));
    }
    head.push_str("\r\n");
    let _ = stream.write_all(head.as_bytes());
    let _ = stream.write_all(body);
}
