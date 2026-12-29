# Relay desktop (React + Java)

The desktop GUI uses React 19, TypeScript and Vite. Its Relay theme follows the web dashboard (same design colours, navigation and UI components). The Java 17 Spring Boot worker, SQLite manifest, file watcher and upload protocol remain unchanged.

## Build and launch

    cd ui
    npm ci
    npm run typecheck
    npm run build
    cd ..
    .\mvnw.cmd package
    java -jar target/file_sync_client-0.0.1-SNAPSHOT.jar --gui

The production UI bundle is included under src/main/resources/desktop-ui, so Maven can package the GUI without Node at runtime. Windows opens Edge or Chrome in a dedicated app-mode window (not a Tauri/Electron installer); if unavailable it opens the default browser. The Java host runs on a random 127.0.0.1 port, supplies only packaged assets, and protects all worker endpoints with a random session token and same-origin mutation checks. A system tray menu reopens or exits the window; closing the window alone does not stop background synchronization. The Exit action stops the worker and closes the host. --swing opens the previous desktop GUI if needed; CLI mode (no flag) is unchanged.

Enter the HTTPS server, username, password and device ID, select local folders and confirm Start. HTTP localhost is allowed only with the explicit development option. Add roots using the native folder picker or absolute paths; invalid, overlapping and app-data directories are rejected. No credential is persisted by the GUI. The existing profile-specific SQLite database is shared with the previous GUI, preserving manifest state, so do not run Swing/CLI and React on the same profile/folders simultaneously.

Overview, folders, connection and activity screens show real worker and watcher health, current counts, queue length and the most recent 100 local file states. This is still upload-only; remote-to-local sync and conflict resolution are not implemented. A running worker does not prove the remote API is reachable.

## Verification

npm run typecheck, npm run build, mvnw.cmd test. ReactDesktopTests exercise the local host, token and origin protections, real Spring worker startup/shutdown against an isolated mock HTTP backend, and an isolated SQLite manifest. The GUI package does not contain passwords or production data.
## Google sign-in (React desktop)
Select Google login in connection settings, configure server/device/folders and start. Relay opens the system browser for Google sign-in using the server's configured public OAuth Client ID. It holds the PKCE verifier in its native process; no Google client secret and no session token is embedded or stored in the browser. Accounts already registered with a password must link Google on the web app first. The same backend user UUID/file ownership remains. Google has a separately isolated local manifest (server + user UUID + device); review duplicate paths before syncing roots previously used by a different local profile. If refresh expires, restart the desktop session and sign in again. CLI and legacy Swing local login remain unchanged.
## Authentication rate limit
Desktop auth requests send X-Device-Id (configured device label or random installation ID under ~/.file-sync-client). File upload ownership still uses the configured sync device ID. Google exchange polls every 3 seconds; a rate-limit response ends the flow instead of hammering the service. The identifier is not an authentication factor.
