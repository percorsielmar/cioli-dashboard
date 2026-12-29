# Cioli Solar

App Android (Kotlin, Compose, Material 3) per confrontare la produzione fotovoltaica di Cioli1917 con quella attesa, riconciliare gli incentivi e ricevere avvisi sulle anomalie. Usa solo la nostra API.

Il progetto è clean-room: nessun codice, risorsa o API di app terze è stato decompilato, copiato o analizzato.

| Cartella | Contenuto |
|---|---|
| `app/` | App Android: `domain` (modelli e calcoli), `data` (API, Room, sessione), `ui`, `sync`, `export` |
| `backend/` | API FastAPI, in modalità `mock` o `live` |
| `openapi/cioli1917.yaml` | Contratto, generato dal codice e verificato dai test |
| `deploy/` | Unit systemd e configurazione Nginx |

## Avvio in locale

```bash
docker compose up --build          # API mock su http://127.0.0.1:8080
./gradlew installDebug             # l'emulatore la raggiunge su 10.0.2.2:8080
```

Credenziali mock: `demo@cioli1917.test` / `demo-password`, oppure token `demo-api-token`.

## Test

```bash
cd backend && pip install -r requirements-dev.txt && pytest
./gradlew testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest     # serve un emulatore o un dispositivo
```

Se cambi l'API, rigenera il contratto con `cd backend && python -m cioli_api.export_openapi`.

## Come si calcolano i numeri

- **Attesa** = irraggiamento (kWh/m²) × potenza (kWp) × Performance Ratio obiettivo. In `live` l'irraggiamento giornaliero è quello satellitare NASA POWER; dove manca si usa la media storica mensile.
- **Performance Ratio** = produzione / (irraggiamento × potenza). È una stima: l'irraggiamento è sul piano orizzontale, non misurato sui moduli.
- **Scostamento**: solo giorni completi con telemetria. Oggi, i giorni senza letture e quelli in `partial_telemetry_days` sono esclusi da entrambi i lati.
- **Stato incentivo**: energia GSE entro il 2% della misurata, pagamento entro 1 € dal dovuto (energia GSE × tariffa).

Il confronto tra energia GSE e produzione vale per incentivi sull'energia **prodotta**. Per ritiro dedicato, scambio sul posto o CER servono i kWh immessi o condivisi, che la dashboard attuale non fornisce.

## API in modalità live

La dashboard esistente (`127.0.0.1:3100` sul VPS) non espone `/api/v1/cioli1917/`. Questo servizio la legge, senza modificarla, e aggiunge login, attesa, riconciliazione e anomalie.

| Variabile | Obbligatoria | Significato |
|---|---|---|
| `API_MODE` | sì | `live` (il default è `mock`) |
| `JWT_SECRET` | sì | Almeno 32 caratteri. Cambiarlo chiude tutte le sessioni |
| `AUTH_EMAIL` | sì | Utente dell'app |
| `AUTH_PASSWORD_HASH` | sì | Output di `python -m cioli_api.auth` |
| `AUTH_API_TOKEN_HASH` | no | SHA-256 del token API; vuoto disattiva l'accesso con token |
| `UPSTREAM_URL` | no | Default `http://127.0.0.1:3100` |
| `PLANTS_FILE` | no | Default `backend/config/plants.live.json` |
| `INCENTIVES_FILE` | no | CSV come `backend/config/incentives.example.csv`; riavviare dopo ogni modifica |
| `ACCESS_TTL_SECONDS`, `REFRESH_TTL_SECONDS` | no | Default 900 e 2592000 |
| `ANOMALY_LOOKBACK_DAYS` | no | Default 365 |

Prima dell'uso reale, correggi in `plants.live.json` `target_performance_ratio` e potenza delle sezioni: i valori attuali (0,80, 3 × 100 kWp) sono ipotesi. Inclinazione e orientamento non sono ancora considerati.

### Installazione sul VPS

```bash
useradd --system --no-create-home cioli-api
mkdir -p /opt/cioli1917-api
cp -r backend/cioli_api backend/config backend/requirements.txt /opt/cioli1917-api/
python3 -m venv /opt/cioli1917-api/.venv
/opt/cioli1917-api/.venv/bin/pip install -r /opt/cioli1917-api/requirements.txt
install -m 600 backend/.env.example /etc/cioli1917-api.env    # poi compilare
cp deploy/cioli1917-api.service /etc/systemd/system/
systemctl daemon-reload && systemctl enable --now cioli1917-api
```

Aggiungi i blocchi di `deploy/nginx-cioli1917-api.conf` al server 443 esistente, poi `nginx -t && systemctl reload nginx`. Verifica con `curl https://cioli1917.percorsisolari.it/api/v1/cioli1917/health`.

- **TLS**: il certificato Certbot del dominio va già bene. L'app si fida solo delle CA di sistema.
- **CORS**: un'app nativa non ne ha bisogno, quindi l'API non invia intestazioni CORS. Se servirà un client web, consenti solo la sua origine, mai `*`.
- **Login**: Nginx limita a 10 tentativi al minuto per IP.

## Build firmata

```bash
keytool -genkeypair -v -keystore ~/cioli-release.jks -alias cioli -keyalg RSA -keysize 4096 -validity 10000

export CIOLI_KEYSTORE=~/cioli-release.jks CIOLI_KEY_ALIAS=cioli
export CIOLI_KEYSTORE_PASSWORD=... CIOLI_KEY_PASSWORD=...
export CIOLI_VERSION_CODE=1

./gradlew assembleRelease    # app/build/outputs/apk/release/app-release.apk
./gradlew bundleRelease      # app/build/outputs/bundle/release/app-release.aab
```

Conserva keystore e password fuori dal repo e in backup: senza, non puoi più aggiornare l'app installata.

| Variabile | Significato |
|---|---|
| `CIOLI_PROD_URL` | Base URL di produzione; deve iniziare con `https://` e finire con `/` |
| `CIOLI_STAGING_URL` | Facoltativa; se presente, nelle impostazioni compare il profilo Staging |

La variante `qa` (`./gradlew assembleQa`) ha lo stesso codice ottimizzato R8 della release, ma può usare l'API mock.

## Limiti noti

- Gli avvisi arrivano con la sincronizzazione periodica (minimo 1 ora), non in tempo reale: le notifiche push FCM non sono incluse.
- I token di rinnovo non si revocano singolarmente; per chiudere tutte le sessioni cambia `JWT_SECRET`.
- L'app usa `security-crypto`, che Google ha deprecato ma resta funzionante.
