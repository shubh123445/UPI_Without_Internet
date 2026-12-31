# ![UPI Without Internet](docs/upi-without-internet.jpg)

A Spring Boot backend and local simulator for delayed, UPI-style payments. A simulated phone creates an encrypted payment without contacting a bank. Nearby devices carry copies to two bridges. When the bridges upload, the backend checks the payment and updates a SQL ledger.

**Scope** — The phone, proximity exchange and connectivity are simulated in one Java process. The dashboard uses localhost. The sender can initiate a payment offline, but the transfer stays pending until a bridge reaches the backend. Only demo accounts and funds are used. No real UPI, Bluetooth hardware, bank authentication or live credentials are involved.

## Run before the interview

Use JDK 17 or 21. Check `java -version` and `javac -version`. The first build needs internet access for Maven and dependencies. The packaged JAR runs offline with Java and includes the database, web server and dashboard assets.

From the repository root in Windows PowerShell

```powershell
.\mvnw.cmd clean verify
java -jar .\target\upi-demo.jar
```

On macOS or Linux

```sh
./mvnw clean verify
java -jar target/upi-demo.jar
```

Open [http://127.0.0.1:8080](http://127.0.0.1:8080) when the log says `Started UpiMeshApplication`. Keep the terminal open. Stop with Ctrl+C. If the port is busy, append `--server.port=8081` and open port 8081. If you already have the packaged JAR, use `java -jar upi-demo.jar` from its folder.

## One-minute walkthrough

Start the default profile for fresh balances. Keep Alice, Bob and ₹500 selected.

| Action | What to show |
| --- | --- |
| **Encrypt payment** | One offline phone holds the packet. Alice still has ₹5,000 and Bob ₹1,000. The activity log shows a ciphertext preview. |
| **Relay packet** | Four copies reach two offline relays and two bridges. Point out the matching packet IDs. Balances are unchanged. |
| **Upload from bridges** | One result is `SETTLED`, the other is `DUPLICATE_DROPPED`. Either bridge can win. The ledger has one row. Alice has ₹4,500 and Bob ₹1,500. |
| **Upload from bridges** again | Both copies are duplicates. Balances and row count stay the same. |
| **Clear packets** | Clears device queues while preserving the cache, ledger and balances. Try ₹99,999 next. The ledger shows `REJECTED` for insufficient funds and balances stay unchanged. |

**How to explain it** — “I separate creating a payment from settling it. The phones relay encrypted copies. Two bridges can deliver the same instruction, so I claim the packet hash atomically and also enforce uniqueness in SQL. I lock both accounts in a fixed order and commit the debit, credit and ledger row together. Until the backend accepts the instruction, the receiver has no guarantee of funds.”

## Implementation details

- **Encryption** — `DemoService` simulates a phone with the server public key. `HybridCryptoService` generates an AES-256 key per payment, encrypts the JSON with AES-GCM, and wraps the key with RSA-2048 OAEP using SHA-256 and MGF1-SHA256. The wire value is Base64 of the wrapped key, 12-byte IV and ciphertext with tag. The encrypted timestamp is named `signedAt` for compatibility. There is no digital signature or sender authentication. The fixed PIN placeholder has no authorization role. Never enter a real PIN.
- **Routing** — All five virtual devices are within range. A gossip round copies packets using a snapshot. The default hop budget is 5. A copy with zero remaining hops cannot be forwarded. Bridge uploads call the same ingestion service as the REST endpoint.
- **Replay checks** — The server checks the encrypted timestamp against a 24-hour age limit and allows at most five minutes of future clock skew. The delivery cache has a separate 24-hour TTL. These elapsed-time checks are independent of hop count.
- **Duplicates** — The delivery key is SHA-256 of decoded ciphertext bytes. A JVM-local atomic claim handles concurrent uploads. Unique constraints on the hash and on (sender, nonce) protect the SQL ledger after cache loss and on re-encryption of the same intent. Each new call to `/api/demo/send` creates a fresh intent. Repeat the upload to simulate a retry.
- **Settlement** — Spring Data JPA locks the two H2 account rows in sorted VPA order within one transaction. Insufficient funds produce a rejected ledger entry. Invalid, stale and duplicate packets move no money.
- **Storage** — Default H2 is in memory and resets on exit. For a persistent ledger run `java -jar target/upi-demo.jar --spring.profiles.active=ledger` from a writable directory. Restart from the same directory and profile to reuse `./data/upimesh.mv.db`. Device queues, cache and RSA keys reset on every restart, so outstanding ciphertext cannot be resumed. Keep the demo on loopback.

## REST walkthrough in PowerShell

Run in a second terminal with the app running. Use a fresh instance or clear packets first. Reload the dashboard after calling the API directly.

```powershell
$base = 'http://127.0.0.1:8080/api'
$body = @{senderVpa='alice@demo'; receiverVpa='bob@demo'; amount=500; ttl=5} | ConvertTo-Json
Invoke-RestMethod "$base/demo/send" -Method Post -ContentType 'application/json' -Body $body
Invoke-RestMethod "$base/mesh/gossip" -Method Post
(Invoke-RestMethod "$base/mesh/flush" -Method Post).results
(Invoke-RestMethod "$base/mesh/flush" -Method Post).results
Invoke-RestMethod "$base/accounts" | Format-Table
Invoke-RestMethod "$base/transactions" | Format-Table
```

Other endpoints include `GET /api/server-key`, `GET /api/mesh/state`, `POST /api/mesh/reset` and `POST /api/bridge/ingest`. The direct ingestion endpoint accepts a full MeshPacket with packetId, ttl, createdAt (epoch milliseconds) and ciphertext. The preview from the demo form is deliberately truncated.

## Tests

`clean verify` runs the Spring integration tests and creates the executable JAR. The suite covers concurrent delivery, cache loss, re-encryption, tampering, stale and future timestamps, invalid amounts, exhausted hops, dashboard rendering and both settlement decisions.
