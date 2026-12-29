The server that comes with the window goes into this folder. `python studio/src-tauri/pack_server.py` puts it here,
after `npm run build` in `studio/frontend` and before `tauri build`. An app built without it can't install or repair itself.
