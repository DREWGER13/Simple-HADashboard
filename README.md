# HA Dashboard (tablet kiosk app for Home Assistant)

A fast fullscreen WebView for your Home Assistant dashboard, plus a tiny built-in
control server so Home Assistant can change the page, show popups, etc. (like browser_mod).

## 1. Build the APK

**Option A - GitHub (no installs):** create a GitHub repo, upload this whole folder (including
the `.github` folder), open the **Actions** tab -> *Build APK* -> **Run workflow**. When it finishes,
download the `HADash-apk` artifact -> `app-debug.apk`.

**Option B - Android Studio:** File -> Open this folder, let it sync, then
Build -> Build APK(s). Output: `app/build/outputs/apk/debug/app-debug.apk`.

## 2. Install on the tablet
Copy the APK over, open it, allow "install unknown apps". (Or `adb install app-debug.apk`.)

## 3. First run
Enter your HA URL (e.g. `http://192.168.1.10:8123/lovelace/0`), tap **Save & open dashboard**.
Log in to HA once; the login persists. Settings shows the tablet's control URL and token.
Touch the screen with **3 fingers** to reopen settings (or use the "HA Dashboard Settings" icon).

## 4. Home Assistant config (configuration.yaml, then restart)

Replace `TABLET_IP`, `8099` and `YOUR_TOKEN` with the values from the app's settings screen.
Give the tablet a DHCP reservation so its IP doesn't change.

```yaml
rest_command:
  tablet_navigate:
    url: "http://TABLET_IP:8099/api/navigate"
    method: POST
    headers:
      Authorization: "Bearer YOUR_TOKEN"
      Content-Type: application/json
    payload: '{"path": {{ path | tojson }}}'
  tablet_popup:
    url: "http://TABLET_IP:8099/api/notify"
    method: POST
    headers:
      Authorization: "Bearer YOUR_TOKEN"
      Content-Type: application/json
    payload: '{"title": {{ title | tojson }}, "message": {{ message | tojson }}, "button": {{ button | default("Close") | tojson }}}'
  tablet_dismiss:
    url: "http://TABLET_IP:8099/api/dismiss"
    method: POST
    headers: { Authorization: "Bearer YOUR_TOKEN" }
  tablet_reload:
    url: "http://TABLET_IP:8099/api/reload"
    method: POST
    headers: { Authorization: "Bearer YOUR_TOKEN" }
  tablet_brightness:
    url: "http://TABLET_IP:8099/api/brightness"
    method: POST
    headers:
      Authorization: "Bearer YOUR_TOKEN"
      Content-Type: application/json
    payload: '{"value": {{ value }}}'

# optional: battery / current page as sensors
rest:
  - resource: http://TABLET_IP:8099/api/status
    scan_interval: 60
    headers:
      Authorization: "Bearer YOUR_TOKEN"
    sensor:
      - name: Tablet battery
        value_template: "{{ value_json.battery }}"
        unit_of_measurement: "%"
        device_class: battery
      - name: Tablet page
        value_template: "{{ value_json.url }}"
```

### Using it

```yaml
# change page
action: rest_command.tablet_navigate
data: { path: /lovelace/kitchen }

# popup that stays until Close is tapped (queues if several arrive)
action: rest_command.tablet_popup
data:
  title: "Doorbell"
  message: "Someone is at the front door"
  button: "Got it"

# dim the screen
action: rest_command.tablet_brightness
data: { value: 40 }        # 1-255, or -1 for system default
```

Doorbell example automation:
```yaml
automation:
  - alias: Doorbell on tablet
    triggers:
      - trigger: state
        entity_id: binary_sensor.doorbell
        to: "on"
    actions:
      - action: rest_command.tablet_navigate
        data: { path: /lovelace/cameras }
      - action: rest_command.tablet_popup
        data: { title: "Doorbell", message: "Someone is at the door" }
```

## API
All endpoints accept GET or POST (query params, form, or JSON) and need the token via
`Authorization: Bearer <token>` (or `?token=`).

| Endpoint | Params |
|---|---|
| `/api/navigate` | `path` (e.g. `/lovelace/kitchen`) or a full `url` |
| `/api/notify` | `title`, `message`, optional `button` text |
| `/api/dismiss` | closes all popups |
| `/api/reload` | reloads the page |
| `/api/brightness` | `value` 1-255, or -1 for system default |
| `/api/status` | returns url, battery, charging, brightness, popup count |

## Notes
- The control server runs while the app is open (it's meant to be the always-on kiosk app).
- **Start on boot:** enabled by default. On Android 10+ you must open Settings in the app and tap
  "Allow 'Display over other apps'", then enable it for HA Dashboard, or Android will block the boot launch.
  The app also launches after being updated/reinstalled. If the tablet has a PIN/lock screen, the launch
  happens after the first unlock. If your tablet maker has aggressive battery management, also set
  the app to "Unrestricted" battery use and allow auto-start in the vendor's settings.
- Control traffic is plain HTTP on your LAN, protected by the token. Don't expose the port to the internet.
- For a cleaner look, pair it with the `kiosk-mode` HACS plugin to hide HA's header/sidebar.
