use std::net::TcpStream;
use std::path::PathBuf;
use std::process::{Child, Command, Stdio};
use std::sync::Mutex;
use std::time::Duration;
use tauri::{Manager, RunEvent};

struct BackendState(Mutex<Option<Child>>);

fn is_local_backend_running() -> bool {
    TcpStream::connect_timeout(
        &"127.0.0.1:8080".parse().expect("valid loopback addr"),
        Duration::from_millis(300),
    )
    .is_ok()
}

fn find_backend_jar() -> Option<PathBuf> {
    let mut candidates = Vec::new();

    if let Ok(exe_path) = std::env::current_exe() {
        if let Some(dir) = exe_path.parent() {
            candidates.push(dir.join("it-service-desk-core.jar"));
            candidates.push(dir.join("it-service-desk-core-1.0.0.jar"));
            candidates.push(dir.join("resources").join("it-service-desk-core.jar"));
        }
    }

    if let Ok(cwd) = std::env::current_dir() {
        candidates.push(cwd.join("..").join("target").join("it-service-desk-core-1.0.0.jar"));
        candidates.push(cwd.join("target").join("it-service-desk-core-1.0.0.jar"));
    }

    candidates.into_iter().find(|p| p.is_file())
}

fn try_spawn_local_backend() -> Option<Child> {
    if is_local_backend_running() {
        return None;
    }
    let jar = find_backend_jar()?;

    let mut cmd = Command::new("java");
    cmd.arg("-jar")
        .arg(&jar)
        .arg("--spring.profiles.active=h2")
        .stdout(Stdio::null())
        .stderr(Stdio::null());

    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }

    cmd.spawn().ok()
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let app = tauri::Builder::default()
        .manage(BackendState(Mutex::new(None)))
        .setup(|app| {
            if let Some(child) = try_spawn_local_backend() {
                if let Ok(mut guard) = app.state::<BackendState>().0.lock() {
                    *guard = Some(child);
                }
            }
            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("erro ao inicializar o IT Service Desk Core Desktop");

    app.run(|app_handle, event| {
        if let RunEvent::Exit = event {
            if let Ok(mut guard) = app_handle.state::<BackendState>().0.lock() {
                if let Some(mut child) = guard.take() {
                    let _ = child.kill();
                }
            }
        }
    });
}
