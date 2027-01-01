# TeamTalk Next audio relay

The Android client requests a temporary MP3 stream for a YouTube URL. Install Python 3 and FFmpeg with libmp3lame. Set YT_DLP_RESOLVER_TOKEN through the service environment. An empty token allows anonymous access.

## Local setup

```bash
python3 -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
python3 app.py
```

`GET /health` returns `{"ok": true}`.

`GET /resolve?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3D...`

## Playback

The resolver returns url, title and expires. Request the returned /stream/<id> URL to play stereo MP3 at 48 kHz and 128 kbit/s. When authentication is enabled, include the Authorization bearer token on both requests.

Stream IDs live in process memory for up to one hour. Route both requests to the same worker. After playback ends or the identifier expires, resolve the source again.

| HTTP status | Check |
| --- | --- |
| 400 | URL encoding, hostname and length |
| 401 | Bearer token |
| 404 | Stream ID, expiry and worker routing |
| 502 | Source availability and yt-dlp |
| 503 | FFmpeg installation or the limit of 1024 pending streams |
