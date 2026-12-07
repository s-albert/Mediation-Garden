# Data and Backup Specification

## 1. Local persistence

`Store` persists app data in private SharedPreferences under the file name `meditationgarden`. JSON arrays are stored under the keys `profiles`, `sequence`, `logs`, and `chants`. An in-progress session checkpoint uses `pendingName`, `pendingStart`, and `pendingDuration`.

Garden data, garden history, and rake settings are stored locally by the garden implementation and are independent of the JSON export described here.

## 2. Routine model

Each profile has a stable UUID string `id`, a non-empty name of at most 200 characters, and the following settings:

| Field | Meaning / accepted range |
|---|---|
| `mode` | 0–2: Duration, Open end, Until time. |
| `minutes` | 1–1200. |
| `untilHour`, `untilMinute` | 0–23 and 0–59. |
| `delaySeconds` | 0–600. |
| `intervalMinutes` | 1–300. |
| `startSound`, `endSound`, `intervalSound` | 0–4, mapped to five bundled recordings. |
| `startCount`, `endCount`, `intervalCount` | 0–10. |
| `volume` | 0–100. |
| `vibration`, `sound`, `loop`, `shake` | Boolean settings. |
| `audio` | Optional audio content URI string; the asset itself is not backed up. |

Routine JSON includes all fields. Missing optional/legacy fields use model defaults; invalid bounded values or an invalid name/ID cause validation failure.

## 3. Logs and chants

- Log entry fields: `id`, `name`, `start` (epoch milliseconds), `duration` (milliseconds), `completed` (boolean), and `notes`.
- Restore requires a non-empty ID and name, a positive start time and duration, and duration no greater than seven days.
- Chant entries require `id`, `name`, and `text`.
- Session entries under one second are not written.
- The checkpoint stores the active session name, start time, and current active duration for interrupted-session recovery.

## 4. JSON backup contract

An export is a UTF-8 JSON object with:

```json
{
  "format": "Meditation Garden Android",
  "version": 1,
  "profiles": [],
  "logs": [],
  "chants": []
}
```

The arrays contain the structures described above. The `sequence` collection, garden state, and external audio bytes are not included. Entitlement is checked with Google Play and is not part of local backup data.

## 5. Restore behavior and compatibility

1. Parse and validate the format identifier, version, and every profile, log, and chant before mutating storage.
2. Initialize default profiles if no profile collection exists yet.
3. Merge incoming records into existing collections by `id`; existing IDs are retained and incoming duplicates are skipped.
4. Commit profiles, logs, and chants together in one SharedPreferences editor commit.

Unsupported format/version, malformed JSON, or invalid entries reject the restore without applying a partial archive. The currently supported version is `1`. Windows Phone XML/profile/database backups are not compatible; import a Meditation Garden Android JSON archive instead.

