# SMS Webhook

QUIK can forward each incoming SMS to an HTTP endpoint from **Settings → Automation → SMS webhook**.

## Delivery

- Delivery runs through Android WorkManager and requires an active network.
- HTTP 408, 429, and 5xx responses are retried with exponential backoff.
- `eventId` and the `Idempotency-Key` header are stable for the same received message.
- Optional HTTP Basic Auth credentials can be configured in the settings screen.
- Use HTTPS on a physical device. Plain HTTP is enabled only for debug builds.

## Payload

```json
{
  "eventId": "e14e59f3-7f8e-3ce0-97cd-6915f3466eeb",
  "sender": "+8613800138000",
  "body": "Your verification code is 864209",
  "receivedAt": 1788153063000,
  "subscriptionId": 1,
  "deviceId": "Pixel 9"
}
```

## Local emulator test

With the backend listening on port 3000:

```bash
adb reverse tcp:3000 tcp:3000
adb emu sms send +8613800138000 "Your verification code is 864209"
```

Use `http://127.0.0.1:3000/api/webhooks/sms` as the emulator's webhook URL.

Build this project with JDK 17:

```bash
export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
./gradlew assembleDebug
```
