# AttendanceSync — Support Guide

**Who this is for:** support staff who install and run AttendanceSync on a **school computer** (Windows or Linux).

This app reads biometric punch records from the school’s **existing database** and sends them to the school attendance **API**. It does **not** install a database server — you connect to what the school already has.

**Java is bundled inside the package.** Schools do **not** need to install Java.

Developers: see **[DEVELOPER.md](DEVELOPER.md)**.

---

## 1. What you need at the school

Collect before install:

| Item | Example / notes |
|------|------------------|
| OS | Windows 10/11 **or** Linux desktop |
| Database type | **SQL Server**, **MySQL/MariaDB**, or **PostgreSQL** |
| DB host | `localhost` or IP like `192.168.1.10` |
| DB port | SQL Server `1433`, MySQL `3306`, PostgreSQL `5432` (unless different) |
| Database name | e.g. `Realtime` |
| DB username / password | Can read punches and update the sync flag column |
| Punch table & columns | Often `Tran_MachineRawPunch` with `MachineNo`, `CardNo`, `PunchDatetime`, `IsSync` |
| School code & name | Used in API calls |
| Primary API URL | Attendance punch endpoint |
| Fallback API URL | Optional |
| Biometric machine IDs | e.g. `101,102,103` |
| Network | PC must reach the DB host **and** the API |

**What you receive from the build team**

| School OS | File / folder to copy |
|-----------|------------------------|
| Windows | `AttendanceSync-windows.zip` **or** folder `AttendanceSync\` (bundled JRE) |
| Linux | `AttendanceSync-linux.tar.gz` **or** folder `AttendanceSync/` (bundled JRE) |

---

## 2. Install on the school PC

### Windows

1. Copy `AttendanceSync-windows.zip` to the school PC.
2. Extract to a fixed folder, for example: `C:\AttendanceSync\`.
3. Open that folder. You should see `AttendanceSync.exe` (and runtime folders). Also ensure `config\` and `logs\` exist next to the app (included in the package).
4. Double-click **`AttendanceSync.exe`**.

No Java install step.

### Linux

1. Copy `AttendanceSync-linux.tar.gz` to the school PC.
2. Extract, for example:

```bash
sudo mkdir -p /opt
sudo tar -xzf AttendanceSync-linux.tar.gz -C /opt/
# results in /opt/AttendanceSync/
```

3. Run the launcher inside the folder (name may be `AttendanceSync` under `bin/` depending on packaging):

```bash
cd /opt/AttendanceSync
./bin/AttendanceSync
# if the launcher is at the folder root instead:
# ./AttendanceSync
```

No Java install step.

**Important:** Keep the whole extracted folder together (`config/`, `logs/`, and the runtime). Do not move only the `.exe` / binary out of the folder.

---

## 3. First-time setup (Setup Wizard)

On **first launch**, the Setup Wizard opens. Complete every step.

### Step A — Welcome

Continue.

### Step B — Database

1. Choose **Engine**: Microsoft SQL Server | MySQL / MariaDB | PostgreSQL.
2. Enter **Host**, **Port**, **Database name**, **Username**, **Password**.
3. Click **Test connection** until it succeeds → **Continue**.

### Step C — Schema (table & columns)

Defaults (change if this school differs):

| Field in app | Default |
|--------------|---------|
| Table | `Tran_MachineRawPunch` |
| Machine | `MachineNo` |
| Card / biometric | `CardNo` |
| Punch time | `PunchDatetime` |
| Sync flag | `IsSync` |
| Synced value | `1` |

Optional: **Preview sample rows** → **Continue**.

### Step D — School & API

1. School code and name.
2. Primary API URL (required).
3. Timeout, sync interval (default 60000 ms = 1 minute).
4. Machine IDs (comma-separated).
5. **Test API** → **Continue**.

### Step E — Review → **Finish**

Settings are saved under `config/application.properties` inside the install folder. The main window then opens.

---

## 4. Features (what you will use)

### Control Panel

| Action | Purpose |
|--------|---------|
| **Start Service** | Auto-sync today’s unsynced punches to the API |
| **Stop / Restart** | Control the sync loop |
| Status / uptime | Running or stopped |
| **Test Database / Test API** | Quick checks |

### Configuration

Change DB, schema, school, API, and machines from the Configuration tab (same fields as first-run setup).

### Monitoring

Live logs. Disk log: `logs/attendance-sync.log`.

### Statistics

Sync counts and basic health (memory / Java runtime info).

### Tools

System info, open logs folder, **export / import config** (backup or clone to another PC).

### Manual Sync

Pick start/end dates and sync that range (missed days / re-send).

### System tray

You can minimize to tray so sync keeps running in the background.

### How auto-sync works

1. On each interval, load today’s punches not marked synced.  
2. Send each allowed machine’s punch to the API.  
3. On success, mark the row synced so it is not sent again.

---

## 5. Daily use

1. Start `AttendanceSync.exe` (Windows) or `./bin/AttendanceSync` (Linux).
2. Confirm service is **Running** (or click **Start Service**).
3. Check **Monitoring** for activity when punches exist.
4. Leave it running (window or tray).

After Settings changes: **Restart Service**.

---

## 6. Configuration reference

File: `config/application.properties` (use the UI when possible).

| Key | Meaning |
|-----|---------|
| `db.type` | `sqlserver` \| `mysql` \| `postgresql` |
| `db.host` / `db.port` / `db.name` | Connection |
| `db.username` / `db.password` | Credentials |
| `db.table` / `db.column.*` | Table and column mapping |
| `school.code` / `school.name` | School identity |
| `api.primary.url` | Sync server URL |
| `machine.ids` | Allowed machines |
| `app.sleep.interval` | Auto-sync wait (ms) |
| `setup.completed` | Set after wizard finishes |

---

## 7. Troubleshooting

| Problem | What to try |
|---------|-------------|
| App won’t start | Keep the full folder; run the `.exe` / `bin/AttendanceSync` from inside it |
| Database test fails | Engine, host, port, firewall, credentials, DB service running |
| API test fails | URL, network/DNS, firewall |
| Nothing syncs | No punches today; wrong schema; machine ID not listed; already synced |
| Need older dates | **Manual Sync** |
| Setup every time | Finish wizard; ensure `config/` is writable |

For escalation: screenshot, `logs/attendance-sync.log`, DB engine/host, API URL (not passwords).

---

## 8. New school checklist

1. [ ] Bundled package copied and extracted  
2. [ ] App starts **without** installing Java  
3. [ ] Wizard completed (DB + API tests OK)  
4. [ ] Schema mapping correct  
5. [ ] Machine IDs correct  
6. [ ] **Start Service** → Running  
7. [ ] Monitoring or Manual Sync verified  
8. [ ] Shortcut created; tray explained  
9. [ ] Config exported/backed up  

---

That is everything support needs to install and run AttendanceSync. Building packages is documented in **[DEVELOPER.md](DEVELOPER.md)**.
