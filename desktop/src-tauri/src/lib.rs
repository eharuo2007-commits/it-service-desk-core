use std::net::TcpStream;
use std::path::PathBuf;
use std::process::{Child, Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::Duration;
use tauri::menu::{Menu, MenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Manager, RunEvent, WindowEvent};
use tauri_plugin_notification::NotificationExt;

struct BackendState(Mutex<Option<Child>>);
struct TrayNotifiedState(AtomicBool);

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
        .arg("--spring.profiles.active=desktop")
        .stdout(Stdio::null())
        .stderr(Stdio::null());

    // Mantém o arquivo H2 (./data/servicedesk.mv.db) sempre junto à pasta do JAR/.exe
    if let Some(parent) = jar.parent() {
        cmd.current_dir(parent);
    }

    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }

    cmd.spawn().ok()
}

fn stop_backend(app_handle: &AppHandle) {
    if let Ok(mut guard) = app_handle.state::<BackendState>().0.lock() {
        if let Some(mut child) = guard.take() {
            let _ = child.kill();
        }
    }
}

fn show_main_window(app_handle: &AppHandle) {
    if let Some(window) = app_handle.get_webview_window("main") {
        let _ = window.show();
        let _ = window.unminimize();
        let _ = window.set_focus();
    }
}

fn setup_tray(app_handle: &AppHandle) -> tauri::Result<()> {
    let open_item = MenuItem::with_id(app_handle, "open", "Abrir IT Service Desk", true, None::<&str>)?;
    let quit_item = MenuItem::with_id(app_handle, "quit", "Sair completamente", true, None::<&str>)?;
    let menu = Menu::with_items(app_handle, &[&open_item, &quit_item])?;

    let mut builder = TrayIconBuilder::new()
        .menu(&menu)
        .tooltip("IT Service Desk Core")
        .show_menu_on_left_click(false)
        .on_menu_event(|app, event| match event.id.as_ref() {
            "open" => show_main_window(app),
            "quit" => {
                stop_backend(app);
                app.exit(0);
            }
            _ => {}
        })
        .on_tray_icon_event(|tray, event| {
            if let TrayIconEvent::Click {
                button: MouseButton::Left,
                button_state: MouseButtonState::Up,
                ..
            } = event
            {
                show_main_window(tray.app_handle());
            }
        });

    if let Some(icon) = app_handle.default_window_icon() {
        builder = builder.icon(icon.clone());
    }

    builder.build(app_handle)?;
    Ok(())
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let app = tauri::Builder::default()
        .plugin(tauri_plugin_notification::init())
        .manage(BackendState(Mutex::new(None)))
        .manage(TrayNotifiedState(AtomicBool::new(false)))
        .setup(|app| {
            if let Some(child) = try_spawn_local_backend() {
                if let Ok(mut guard) = app.state::<BackendState>().0.lock() {
                    *guard = Some(child);
                }
            }
            setup_tray(app.handle())?;
            Ok(())
        })
        .on_window_event(|window, event| {
            if let WindowEvent::CloseRequested { api, .. } = event {
                api.prevent_close();
                let _ = window.hide();
                let app_handle = window.app_handle();
                let already_notified = app_handle
                    .state::<TrayNotifiedState>()
                    .0
                    .swap(true, Ordering::Relaxed);
                if !already_notified {
                    let _ = app_handle
                        .notification()
                        .builder()
                        .title("IT Service Desk Core")
                        .body("O app continua ativo na bandeja do sistema. Clique no ícone para reabrir ou sair.")
                        .show();
                }
            }
        })
        .build(tauri::generate_context!())
        .expect("erro ao inicializar o IT Service Desk Core Desktop");

    app.run(|app_handle, event| {
        if let RunEvent::Exit = event {
            stop_backend(app_handle);
        }
    });
}
