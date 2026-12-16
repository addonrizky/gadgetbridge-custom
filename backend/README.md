# Watch data receiver

Minimal server for the sample uploader in the Android app.

    API_TOKEN=secret PORT=3000 node server.js

`POST /api/samples` with header `Authorization: Bearer <API_TOKEN>` and body
`{"deviceId":"...","deviceName":"...","samples":[{"ts":1700000000,"steps":10,"heartRate":72}]}`.
Samples are appended to `samples.jsonl`. Replace with a real database later.
