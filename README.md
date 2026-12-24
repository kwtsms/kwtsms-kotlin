<picture>
  <source media="(prefers-color-scheme: dark)" srcset=".github/assets/readme-header-dark.png">
  <img alt="kwtSMS for Kotlin: SMS and OTP through kwtSMS" src=".github/assets/readme-header-light.png">
</picture>

# kwtSMS Kotlin Client

[![Test](https://github.com/kwtsms/kwtsms-kotlin/actions/workflows/test.yml/badge.svg)](https://github.com/kwtsms/kwtsms-kotlin/actions/workflows/test.yml)
[![CodeQL](https://github.com/kwtsms/kwtsms-kotlin/actions/workflows/codeql.yml/badge.svg)](https://github.com/kwtsms/kwtsms-kotlin/actions/workflows/codeql.yml)
[![GitGuardian](https://github.com/kwtsms/kwtsms-kotlin/actions/workflows/gitguardian.yml/badge.svg)](https://github.com/kwtsms/kwtsms-kotlin/actions/workflows/gitguardian.yml)
[![Release](https://img.shields.io/github/v/release/kwtsms/kwtsms-kotlin)](https://github.com/kwtsms/kwtsms-kotlin/releases/latest)
[![JitPack](https://jitpack.io/v/kwtsms/kwtsms-kotlin.svg)](https://jitpack.io/#kwtsms/kwtsms-kotlin)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9%2B-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Java 8+](https://img.shields.io/badge/Java-8%2B-blue.svg)](https://adoptium.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)

Official Kotlin/JVM client for the [kwtSMS](https://www.kwtsms.com) SMS gateway API. Zero dependencies, thread-safe, works on Android and server-side JVM.

## About kwtSMS

kwtSMS is a Kuwaiti SMS gateway trusted by top businesses to deliver messages anywhere in the world, with private Sender ID, free API testing, non-expiring credits, and competitive flat-rate pricing. Secure, simple to integrate, built to last. Open a free account in under 1 minute, no paperwork or payment required. [Click here to get started](https://www.kwtsms.com/cportal/signup/?utm_source=kotlin&utm_medium=readme&utm_campaign=integrations) 👍

## Prerequisites

You need **Java** (8 or newer) and **Gradle** installed. If you are using Android Studio, both are already included.

### Step 1: Check if Java is installed

```bash
java -version
```

If not installed:
- **All platforms:** Download from https://adoptium.net/ (Temurin JDK, free)
- **macOS:** `brew install openjdk`
- **Ubuntu/Debian:** `sudo apt update && sudo apt install default-jdk`

### Step 2: Add JitPack repository

In your `settings.gradle.kts` (or `build.gradle.kts` under `repositories`):

```kotlin
repositories {
    mavenCentral()
    maven("https://jitpack.io")
}
```

### Step 3: Add kwtsms dependency

In your `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.kwtsms:kwtsms-kotlin:0.4.0")
}
```

Then sync your project (Android Studio: click "Sync Now", or run `./gradlew build`).

## Quick Start

```kotlin
import com.kwtsms.KwtSMS

fun main() {
    // Load credentials from .env file or environment variables
    val sms = KwtSMS.fromEnv()

    // Verify credentials
    val verify = sms.verify()
    println("Balance: ${verify.balance} credits")

    // Send an SMS
    val result = sms.send("965XXXXXXXX", "Hello from kwtSMS!")
    println("Result: ${result.result}, Message ID: ${result.msgId}")
}
```

## Setup / Configuration

Create a `.env` file in your project root:

```ini
KWTSMS_USERNAME=kotlin_username
KWTSMS_PASSWORD=kotlin_password
KWTSMS_SENDER_ID=YOUR-SENDERID
KWTSMS_TEST_MODE=1                # 1, true, yes or on (any case, spaces ignored) = test mode; any other value or unset = live
KWTSMS_LOG_FILE=
```

Environment variables take precedence over `.env` file values. Set `KWTSMS_TEST_MODE=0` when ready for production.

## Credential Management

### Environment variables / .env file (default)

```kotlin
val sms = KwtSMS.fromEnv()  // reads KWTSMS_USERNAME, KWTSMS_PASSWORD, etc.
```

### Constructor injection

```kotlin
val sms = KwtSMS(
    username = "kotlin_username",
    password = "kotlin_password",
    senderId = "YOUR-SENDERID",
    testMode = true
)
```

### For Android apps

**Backend proxy (strongly recommended):** Your mobile app calls YOUR backend server, which holds the kwtSMS credentials and makes the API call. The app never touches the SMS API directly. This is the only pattern that fully protects credentials.

**If direct API access is required (not recommended):**
- Store credentials in `EncryptedSharedPreferences`
- Provide a settings Activity for entering/updating credentials
- Include a "Test Connection" button that calls `verify()`
- NEVER store credentials in `strings.xml`, `BuildConfig` fields, or hardcoded in source

**Loading from Firebase Remote Config:**

```kotlin
val config = Firebase.remoteConfig
config.fetchAndActivate().addOnCompleteListener {
    val sms = KwtSMS(
        username = config.getString("kwtsms_username"),
        password = config.getString("kwtsms_password")
    )
}
```

**Bot protection for Android (Google Play Integrity API):**

Android apps do NOT need CAPTCHA. Use Google Play Integrity API instead - it verifies app genuineness and device integrity, blocking scripts, bots, and modified binaries. Verify the integrity token on your backend server before allowing OTP sends. See [Play Integrity documentation](https://developer.android.com/google/play/integrity).

## Methods

### `verify()`

Test credentials and get balance. Never throws.

```kotlin
val result: VerifyResult = sms.verify()
// result.ok      -> true if credentials are valid
// result.balance -> current balance (Double?)
// result.error   -> error message if ok is false
```

### `balance()`

Get current SMS credit balance. Returns cached value if API call fails.

```kotlin
val balance: Double? = sms.balance()
```

### `send(mobile, message, sender?)`

Send SMS to one or more phone numbers.

```kotlin
// Single number
val result: SendResult = sms.send("965XXXXXXXX", "Hello!")

// Multiple numbers (comma-separated)
val result = sms.send("965XXXXXXXX,96512345678", "Hello!")

// Multiple numbers (list)
val result = sms.send(listOf("965XXXXXXXX", "96512345678"), "Hello!")

// Custom sender ID
val result = sms.send("965XXXXXXXX", "Hello!", "MY-SENDER")
```

**SendResult fields:**

| Field | Type | Description |
|-------|------|-------------|
| `result` | `String` | `"OK"` or `"ERROR"` |
| `msgId` | `String?` | Message ID (save for status/DLR lookups) |
| `numbers` | `Int?` | Count of numbers accepted |
| `pointsCharged` | `Double?` | Credits consumed |
| `balanceAfter` | `Double?` | Balance after send (save to avoid extra API calls) |
| `unixTimestamp` | `Long?` | Server timestamp (GMT+3, not UTC) |
| `code` | `String?` | Error code (e.g., `"ERR003"`) |
| `description` | `String?` | Error description from API |
| `action` | `String?` | Developer-friendly guidance |
| `invalid` | `List<InvalidEntry>` | Numbers that failed local validation |
| `blockedNumbers` | `List<String>` | OK result: numbers whose owners block SMS, not sent and not charged. When every number is blocked, `code` is `ERR038` |

Credit values (`pointsCharged`, `balanceAfter`, balance) use the exact decimal values when the API sends them.

### Unknown outcome and client reference

If a send may have reached kwtSMS but the answer was lost (read timeout, connection reset or closed, a redirect, HTTP 5xx, empty or non-JSON reply), the code is `UNKNOWN_OUTCOME`. Check the Sending Queue or message reports in your account before you send again. The library never retries it. A network error without a code means the request never reached kwtSMS.

When `send()` has more than 200 numbers and some batches fail, `errors` on the result lists each failed batch with its number, code and message. A batch is 200 of your valid numbers after duplicates are removed. Do not send the accepted batches again.

You can give a send your own reference (`clientRef`, max 128 characters, up to 200 numbers per call). It is kept in this process only and never sent to the API:

- the same reference after an OK or unknown result returns that result and sends nothing (`alreadySent` is true for a repeated OK);
- while the first send is running it returns `SEND_IN_PROGRESS`;
- an API or network error frees the reference;
- the same reference with other numbers, message, sender ID or test mode returns `REFERENCE_REUSED` and nothing is sent, also while the first send is running (the order of the numbers and duplicates do not count): use a new reference for each new message;
- a reference with more than 200 numbers is refused and nothing is sent;
- only the last 1000 references are remembered; the oldest finished ones are dropped, and one whose send is still running is always kept.

```kotlin
val result = sms.send("965XXXXXXXX", "Your OTP for MYAPP is: 123456", clientRef = "order-1042-otp")
if (result.code == "UNKNOWN_OUTCOME") {
    println(result.action) // check the account before you send again
}
```

In a bulk send, a lost batch appears in `errors` with the code `UNKNOWN_OUTCOME` and the other batches are still sent. `send()` with more than 200 numbers then reports `UNKNOWN_OUTCOME` as its code.

### `sendBulk(mobiles, message, sender?)`

Send to >200 numbers with automatic batching.

```kotlin
val result: BulkSendResult = sms.sendBulk(phoneList, "Bulk message")
// result.result       -> "OK", "PARTIAL", or "ERROR"
// result.batches      -> number of batches sent
// result.numbers      -> total numbers accepted
// result.pointsCharged -> total credits consumed
// result.balanceAfter -> balance after last batch
// result.unixTimestamp -> server timestamp from last batch (GMT+3)
// result.msgIds       -> list of message IDs (one per batch)
// result.errors       -> List<BatchError>(batch, code, description)
// result.invalid      -> numbers that failed local validation
// result.action       -> developer guidance for error (if applicable)
```

### `validate(phones)`

Validate phone numbers with the kwtSMS API.

```kotlin
val result: ValidateResult = sms.validate(listOf("965XXXXXXXX", "+96512345678"))
// result.ok       -> valid and routable numbers
// result.er       -> format errors
// result.nr       -> no route (country not activated)
// result.rejected -> locally rejected (email, too short, etc.)
```

### `senderIds()`

List available sender IDs.

```kotlin
val result: SenderIdResult = sms.senderIds()
// result.senderIds -> ["KWT-SMS", "MY-APP"]
```

### `coverage()`

List active country prefixes.

```kotlin
val result: CoverageResult = sms.coverage()
// result.prefixes -> ["965", "966", "971", ...]
```

### `status(msgId)`

Check message queue status.

```kotlin
val result: StatusResult = sms.status("f4c841adee210f31307633ceaebff2ec")
// result.status            -> "sent", "pending", etc.
// result.statusDescription -> human-readable status
```

### `deliveryReport(msgId)`

Get delivery reports (international numbers only, not available for Kuwait).

```kotlin
val result: DeliveryReportResult = sms.deliveryReport("f4c841adee210f31307633ceaebff2ec")
// result.report -> list of DeliveryReportEntry(number, status)
```

## Utility Functions

### `PhoneUtils.normalizePhone(phone)`

```kotlin
import com.kwtsms.PhoneUtils

PhoneUtils.normalizePhone("+965XXXXXXXX")      // "965XXXXXXXX"
PhoneUtils.normalizePhone("00965XXXXXXXX")     // "965XXXXXXXX"
PhoneUtils.normalizePhone("965 XXXX XXXX")     // "965XXXXXXXX"
PhoneUtils.normalizePhone("٩٦٥XXXXXXXX")    // "965XXXXXXXX" (Arabic-Indic digits)
PhoneUtils.normalizePhone("+9660559876543")    // "966559876543" (trunk prefix stripped)
```

### `PhoneUtils.validatePhoneInput(phone)`

```kotlin
val (valid, error, normalized) = PhoneUtils.validatePhoneInput("+965XXXXXXXX")
// valid=true, error=null, normalized="965XXXXXXXX"

val (valid, error, _) = PhoneUtils.validatePhoneInput("user@example.com")
// valid=false, error="'user@example.com' is an email address, not a phone number"
```

### `MessageUtils.cleanMessage(text)`

```kotlin
import com.kwtsms.MessageUtils

MessageUtils.cleanMessage("Hello 😀 World")     // "Hello  World"
MessageUtils.cleanMessage("<b>Bold</b>")         // "Bold"
MessageUtils.cleanMessage("\uFEFFBOM text")      // "BOM text"
MessageUtils.cleanMessage("OTP: ١٢٣٤")          // "OTP: 1234"
```

### `PhoneUtils.findCountryCode(normalized)`

Match a country code from a normalized phone number. Tries 3-digit codes first, then 2-digit, then 1-digit (longest match wins).

```kotlin
PhoneUtils.findCountryCode("965XXXXXXXX")   // "965" (Kuwait)
PhoneUtils.findCountryCode("201012345678")  // "20" (Egypt)
PhoneUtils.findCountryCode("12125551234")   // "1" (USA/Canada)
PhoneUtils.findCountryCode("99999999999")   // null (unknown)
```

### `PhoneUtils.validatePhoneFormat(normalized)`

Validate a normalized phone number against country-specific format rules (local length + mobile starting digits). Numbers with no matching country rules pass through.

```kotlin
PhoneUtils.validatePhoneFormat("965XXXXXXXX")  // Pair(true, null)
PhoneUtils.validatePhoneFormat("96518765432")  // Pair(false, "Invalid Kuwait mobile number: after +965 must start with 4, 5, 6, 9")
PhoneUtils.validatePhoneFormat("96655987")     // Pair(false, "Invalid Saudi Arabia number: expected 9 digits after +966, got 5")
```

### `PhoneUtils.PHONE_RULES`

80+ country-specific phone validation rules. Each entry maps a country code to valid local number lengths and mobile starting digits.

```kotlin
val kuwaitRule = PhoneUtils.PHONE_RULES["965"]
// PhoneRule(localLengths=[8], mobileStartDigits=["4", "5", "6", "9"])

val saudiRule = PhoneUtils.PHONE_RULES["966"]
// PhoneRule(localLengths=[9], mobileStartDigits=["5"])
```

Countries not in the rules table pass through with generic E.164 validation (7-15 digits).

### `PhoneUtils.COUNTRY_NAMES`

Human-readable country names by country code, used in validation error messages.

```kotlin
PhoneUtils.COUNTRY_NAMES["965"]  // "Kuwait"
PhoneUtils.COUNTRY_NAMES["966"]  // "Saudi Arabia"
```

## Balance Caching

The client caches balance information to reduce unnecessary API calls:

- `sms.cachedBalance`: updated after every `verify()` and successful `send()` call
- `sms.cachedPurchased`: updated after `verify()` calls

`balance()` returns the live balance on success. If the API call fails, it returns the cached value. Returns `null` if no cached value exists.

```kotlin
val result = sms.send("965XXXXXXXX", "Hello!")
println("Balance after send: ${result.balanceAfter}")  // from API response
println("Cached balance: ${sms.cachedBalance}")        // same value, cached

// No need to call balance() after send, the value is already available
```

## Input Sanitization

`send()` automatically calls `cleanMessage()` on every message before sending. Three categories of content cause silent delivery failure (API returns OK, but the message gets stuck in the queue and is never delivered):

| Content | Effect | What cleanMessage() does |
|---------|--------|--------------------------|
| Emojis | Stuck in queue, credits wasted, no error | Stripped |
| Hidden control characters (BOM, zero-width space, soft hyphen) | Spam filter rejection or queue stuck | Stripped |
| Arabic/Hindi numerals in body | OTP codes render inconsistently | Converted to Latin digits |
| HTML tags | ERR027 rejection | Stripped |

Arabic text is fully supported and preserved. Only digits, invisible chars, emojis, control chars, and HTML are affected.

## User-Agent

Every API request carries the User-Agent `kwtsms-kotlin/<version>`: the library name and version only, no
personal or customer data. Pass your own product token as `appName` to put it in front:

```kotlin
val sms = KwtSMS(username, password, senderId = "MY-SENDER", appName = "my-shop/2.1.0")
// User-Agent: my-shop/2.1.0 kwtsms-kotlin/0.4.0
```

## Error Handling

```kotlin
val result = sms.send("965XXXXXXXX", "Hello!")
when (result.result) {
    "OK" -> {
        println("Sent! Balance: ${result.balanceAfter}")
    }
    "ERROR" -> {
        println("Error: ${result.description}")
        println("Action: ${result.action}")
    }
}
```

### Common error codes

| Code | Meaning | Action |
|------|---------|--------|
| ERR003 | Wrong credentials | Check KWTSMS_USERNAME and KWTSMS_PASSWORD |
| ERR006 | No valid numbers | Include country code (e.g., 965XXXXXXXX) |
| ERR009 | Empty message | Provide non-empty message text |
| ERR010 | Zero balance | Recharge at kwtsms.com |
| ERR013 | Queue full | Auto-retried with backoff |
| ERR025 | Invalid number format | Use digits-only international format |
| ERR028 | Sent to the same number too soon. | Duplicate SMS protection is opt-in per account; wait for the account's window (10 seconds by default) |

All 29 error codes are mapped. Access the full map via `API_ERRORS`:

```kotlin
import com.kwtsms.API_ERRORS

for ((code, action) in API_ERRORS) {
    println("$code: $action")
}
```

## Phone Number Formats

| Input | Normalized | Valid? |
|-------|-----------|--------|
| `965XXXXXXXX` | `965XXXXXXXX` | Yes |
| `+965XXXXXXXX` | `965XXXXXXXX` | Yes |
| `00965XXXXXXXX` | `965XXXXXXXX` | Yes |
| `965 XXXX XXXX` | `965XXXXXXXX` | Yes |
| `965-XXXX-XXXX` | `965XXXXXXXX` | Yes |
| `٩٦٥XXXXXXXX` (Arabic-Indic digits) | `965XXXXXXXX` | Yes |
| `+9660559876543` | `966559876543` | Yes (Saudi trunk prefix stripped) |
| `9710501234567` | `971501234567` | Yes (UAE trunk prefix stripped) |
| `user@example.com` | | No (email) |
| `12345` | | No (too short) |
| `abcdef` | | No (no digits) |
| `96518765432` | | No (invalid Kuwait mobile prefix) |

## Test Mode

Set `KWTSMS_TEST_MODE=1` or pass `testMode = true` to the constructor. In test mode:
- Messages enter the kwtSMS queue but are NOT delivered to handsets
- Their credits are held until you delete them from the Sending Queue in your kwtsms.com account
- Test messages appear in the Sending Queue at kwtsms.com

Set `KWTSMS_TEST_MODE=0` before going live.

## Sender ID

`KWT-SMS` is a shared test sender. It causes delivery delays, is blocked on Virgin Kuwait numbers, and must never be used in production.

Register a private Sender ID through your kwtSMS account:
- **Promotional** (10 KD): for marketing, offers, announcements
- **Transactional** (15 KD): for OTP, alerts, notifications (bypasses DND)

For OTP/authentication, you MUST use a **Transactional** Sender ID. Promotional sender IDs are filtered by DND (Do Not Disturb) on Zain and Ooredoo, meaning OTP messages silently fail to deliver and credits are still deducted.

Sender ID is **case sensitive**: `Kuwait` is not the same as `KUWAIT`.

## What's Handled Automatically

- Phone number normalization (Arabic digits, +/00 prefix, spaces, dashes, trunk prefix)
- Country-specific phone validation (80+ countries, local length + mobile prefix)
- Domestic trunk prefix stripping (e.g., 9660559... to 966559...)
- Phone number deduplication before sending
- Local phone validation before API calls (no wasted requests)
- Message cleaning (emojis, HTML, invisible chars, Arabic digits)
- Empty-after-cleaning detection
- Auto-batching for >200 numbers
- ERR013 (queue full) retry with exponential backoff
- Balance caching from send responses
- Error enrichment with developer-friendly action messages
- Password masking in logs
- Optional JSONL log of all API calls (never crashes main flow). No log file is written by default. To keep one, set `logFile` or `KWTSMS_LOG_FILE` to a full path outside any web folder: it holds phone numbers and message texts.

## Security Checklist

```
BEFORE GOING LIVE:
[ ] Bot protection enabled (CAPTCHA for web, Play Integrity for Android)
[ ] Rate limit per phone number (max 3-5/hour)
[ ] Rate limit per IP address (max 10-20/hour)
[ ] Rate limit per user/session if authenticated
[ ] Monitoring/alerting on abuse patterns
[ ] Admin notification on low balance
[ ] Test mode OFF (KWTSMS_TEST_MODE=0)
[ ] Private Sender ID registered (not KWT-SMS)
[ ] Transactional Sender ID for OTP (not promotional)
```

## Best Practices

### 1. Validate before calling the API

The #1 cause of wasted API calls is sending invalid input and letting the API reject it. Validate locally first:

```kotlin
// BAD: sends everything to the API, wastes round-trips
val result = sms.send(userPhone, userMessage)

// GOOD: validate locally, only send clean input
val (valid, error, normalized) = PhoneUtils.validatePhoneInput(userPhone)
if (!valid) return mapOf("error" to error)

val message = MessageUtils.cleanMessage(userMessage)
if (message.isBlank()) return mapOf("error" to "Message is empty after cleaning.")

val result = sms.send(normalized!!, message)
```

| Check | When | Why |
|-------|------|-----|
| Phone number format | Before `send()` | Reject emails, too-short numbers, non-numeric input locally |
| Message not empty | Before `send()` | Don't waste an API call to get ERR009 |
| Country prefix active | Before `send()` | Call `coverage()` once at startup, cache prefixes. Reject unsupported countries locally |
| Balance sufficient | Before `send()` | Use `cachedBalance` from previous sends. If 0, show error immediately |
| Sender ID valid | Before `send()` | Cache `senderIds()` result. Reject unknown senders locally |

### 2. User-facing error messages

Never expose raw API errors like "ERR006" to end users. Map them to friendly messages:

| Situation | Raw error | Show to user |
|-----------|----------|--------------|
| Invalid phone | ERR006, ERR025 | "Please enter a valid phone number (e.g., +965 XXXX XXXX)." |
| Wrong credentials | ERR003 | "SMS service is temporarily unavailable. Please try again later." |
| No balance | ERR010, ERR011 | "SMS service is temporarily unavailable. Please try again later." |
| Country not supported | ERR026 | "SMS delivery to this country is not available." |
| Rate limited | ERR028 | "Please wait a moment before requesting another code." |
| Message rejected | ERR031, ERR032 | "Your message could not be sent. Please try again with different content." |
| Network error | connection timeout | "Could not connect to SMS service. Check your internet connection." |
| Queue full | ERR013 | "SMS service is busy. Please try again in a few minutes." |

**Key principle:** User-recoverable errors (bad phone, rate limited) get helpful messages. System-level errors (auth, balance, network) get a generic message + admin alert.

### 3. OTP requirements

- Always include app name: `"Your OTP for APPNAME is: 123456"`
- Resend timer: minimum 3-4 minutes (KNET standard is 4 minutes)
- OTP expiry: 3-5 minutes
- Always generate a new code on resend, invalidate previous codes
- Use **Transactional** Sender ID (promotional is filtered by DND)
- Send to one number per request (never batch OTP sends)

### 4. Country coverage pre-check

Call `coverage()` once at startup and cache the active prefixes. Before every send, check the number's country prefix against the cache. If the country is not active, return an error immediately without hitting the API.

### 5. Balance monitoring

- Save `balanceAfter` from every send response to your database/cache
- Set up low-balance alerts (e.g., below 50 credits)
- Before bulk sends, estimate cost (recipients x pages) and warn if the saved balance is insufficient. Use the saved balance; do not call `balance()` before every send

## Examples

See the [`examples/`](examples/) directory for complete runnable examples:

| Example | Description |
|---------|-------------|
| [01-basic-usage](examples/01-basic-usage/) | Verify credentials, send a message, check status |
| [02-otp-flow](examples/02-otp-flow/) | OTP generation, sending, and verification |
| [03-bulk-sms](examples/03-bulk-sms/) | Sending to large number lists with auto-batching |
| [04-ktor-endpoint](examples/04-ktor-endpoint/) | Web framework integration with input validation |
| [05-error-handling](examples/05-error-handling/) | Handling all error codes and edge cases |
| [06-otp-production](examples/06-otp-production/) | Production OTP with DB, rate limiting, CAPTCHA |

## FAQ

**1. My message was sent successfully (result: OK) but the recipient didn't receive it. What happened?**

Check the **Sending Queue** at [kwtsms.com](https://www.kwtsms.com/login/). If your message is stuck there, it was accepted by the API but not dispatched. Common causes are emoji in the message, hidden characters from copy-pasting, or spam filter triggers. Delete it from the queue to recover your credits. Also verify that `test` mode is off (`KWTSMS_TEST_MODE=0`). Test messages are queued but never delivered.

**2. What is the difference between Test mode and Live mode?**

**Test mode** (`KWTSMS_TEST_MODE=1`) sends your message to the kwtSMS queue but does NOT deliver it to the handset. Its credits are held until you delete it from the Sending Queue in your kwtsms.com account. Use this during development. **Live mode** (`KWTSMS_TEST_MODE=0`) delivers the message for real and deducts credits. Always develop in test mode and switch to live only when ready for production.

**3. What is a Sender ID and why should I not use "KWT-SMS" in production?**

A **Sender ID** is the name that appears as the sender on the recipient's phone (e.g., "MY-APP" instead of a random number). `KWT-SMS` is a shared test sender. It causes delivery delays, is blocked on Virgin Kuwait, and should never be used in production. Register your own private Sender ID through your kwtSMS account. For OTP/authentication messages, you need a **Transactional** Sender ID to bypass DND (Do Not Disturb) filtering.

**4. I'm getting ERR003 "Authentication error". What's wrong?**

You are using the wrong credentials. The API requires your **API username and API password**, NOT your account mobile number. Log in to [kwtsms.com](https://www.kwtsms.com/login/), go to Account > API settings, and check your API credentials. Also make sure you are using POST (not GET) and `Content-Type: application/json`.

**5. Can I send to international numbers (outside Kuwait)?**

Yes, to about 200 countries. On new accounts international sending is off. Ask kwtSMS support to open the countries you need. International sending has a daily limit; over it, the API returns ERR035. The countries and prices are on https://www.kwtsms.com/coverage/.

Rules in short:
- Transactional messages only (OTP, payment links). No bulk or promotional messages.
- The Sender ID abroad is KWT-SMS. You can register your own Sender ID in a country only if you hold an active business license in that country (same name as in Kuwait).
- Many networks abroad filter messages with links, and the credits are still deducted.
- International traffic has limits (share of your traffic, warnings and a daily maximum). International coverage also raises your exposure to bot abuse, so protect your OTP and sign-up forms (CAPTCHA, rate limits).

Current rules, limits and credits per country: https://www.kwtsms.com/faq/send-international-sms-messages.html

**6. Why does my message show "KWT-SMS" as the sender abroad?**

Outside Kuwait, messages are sent with the Sender ID KWT-SMS. Your own Sender ID works in another country only if you hold an active business licence in that country (same name as in Kuwait). Inside Kuwait, your own Sender ID shows as usual.

<div dir="rtl">

**لماذا يظهر اسم المرسل "KWT-SMS" عند الإرسال إلى خارج الكويت؟**

خارج الكويت تُرسل الرسائل باسم المرسل KWT-SMS. لا يعمل اسم المرسل الخاص بكم في دولة أخرى إلا إذا كان لديكم ترخيص تجاري ساري في تلك الدولة (بنفس الاسم المستخدم في الكويت). داخل الكويت يظهر اسم المرسل الخاص بكم كالمعتاد.

</div>

## Help & Support

- **[kwtSMS FAQ](https://www.kwtsms.com/faq/)**: Answers to common questions about credits, sender IDs, OTP, and delivery
- **[kwtSMS Support](https://www.kwtsms.com/support.html)**: Open a support ticket or browse help articles
- **[Contact kwtSMS](https://www.kwtsms.com/#contact)**: Reach the kwtSMS team directly for Sender ID registration and account issues
- **[API Documentation (PDF)](https://www.kwtsms.com/doc/KwtSMS.com_API_Documentation_v41.pdf)**: kwtSMS REST API v4.1 full reference
- **[kwtSMS Dashboard](https://www.kwtsms.com/login/)**: Recharge credits, buy Sender IDs, view message logs, manage coverage
- **[Other Integrations](https://www.kwtsms.com/integrations.html)**: Plugins and integrations for other platforms and languages

## License

MIT
