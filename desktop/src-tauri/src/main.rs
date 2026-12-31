// Evita abrir janela de console extra no Windows em builds de release
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    it_service_desk_core_desktop_lib::run()
}
