package com.kwtsms

import java.security.MessageDigest

/**
 * Official Kotlin client for the kwtSMS SMS gateway API.
 *
 * Thread-safe: this class can be shared across threads.
 * All methods are blocking (no coroutine dependency required).
 *
 * @param username API username (not your account mobile number)
 * @param password API password
 * @param senderId Sender ID (default: "KWT-SMS" for testing only)
 * @param testMode When true, messages enter the queue but are not delivered; their credits are held until you
 *   delete them from the Sending Queue in your kwtsms.com account (test sends are not free)
 * @param logFile Path to JSONL log file (empty string to disable logging)
 * @param appName Product token of the calling app or plugin, e.g. "kwtsms-wordpress/3.5.2", sent before the
 *   library token in the User-Agent (added for per-integration counts)
 */
class KwtSMS(
    private val username: String,
    private val password: String,
    private val senderId: String = "KWT-SMS",
    private val testMode: Boolean = false,
    private val logFile: String = "",
    appName: String = ""
) {
    /** keeps the 5-argument JVM constructor signature for existing Java callers. */
    constructor(
        username: String,
        password: String,
        senderId: String,
        testMode: Boolean,
        logFile: String
    ) : this(username, password, senderId, testMode, logFile, "")

    /** The User-Agent this client sends: "[app token ]kwtsms-kotlin/<VERSION>". */
    val userAgent: String = buildUserAgent(appName)

    @Volatile
    var cachedBalance: Double? = null
        private set

    @Volatile
    var cachedPurchased: Double? = null
        private set

    /** What a reference was used for and what came of it; result is null while the send is still running. */
    private class ClientRef(val hash: ByteArray, var result: SendResult? = null)

    private val clientRefs = LinkedHashMap<String, ClientRef>()

    // Internal so tests can point the client at a local server.
    internal var baseUrl = ApiRequest.BASE_URL
    internal var timeoutMs = ApiRequest.TIMEOUT_MS

    override fun toString(): String = "KwtSMS(senderId=$senderId, testMode=$testMode)"

    companion object {
        private const val MAX_BATCH_SIZE = 200
        private const val BATCH_DELAY_MS = 500L
        private val ERR013_RETRY_DELAYS = longArrayOf(30_000L, 60_000L, 120_000L)
        private const val CLIENT_REF_MAX_LENGTH = 128
        private const val CLIENT_REF_MAX_ENTRIES = 1000
        private const val UNKNOWN_OUTCOME = "UNKNOWN_OUTCOME"

        /** Library version, sent in the User-Agent. Generated from build.gradle.kts. */
        const val VERSION: String = LIBRARY_VERSION

        /**
         * Build the User-Agent from an optional app token. The token is caller input, so control characters
         * (CR/LF would split the header) and non-ASCII characters are removed, whitespace runs become '-',
         * leading and trailing '-' are trimmed, and it is cut to 64 characters. Empty gives the library token only.
         * added for per-integration counts.
         */
        @JvmStatic
        @JvmOverloads
        fun buildUserAgent(appName: String = ""): String {
            val kept = appName.filter { (it in ' '..'~') || (it.code > 0x9f && it.isWhitespace()) }
            var app = kept.replace(Regex("\\s+"), "-").trim('-')
            if (app.length > 64) app = app.substring(0, 64).trimEnd('-')
            val lib = "kwtsms-kotlin/$VERSION"
            return if (app.isEmpty()) lib else "$app $lib"
        }

        /**
         * KWTSMS_TEST_MODE accepts 1, true, yes, on (case-insensitive, trimmed).
         * Why: only "1" was accepted, so KWTSMS_TEST_MODE=true sent LIVE SMS
         */
        internal fun parseTestMode(value: String?): Boolean =
            value?.trim()?.lowercase() in setOf("1", "true", "yes", "on")

        /**
         * Create a KwtSMS client from environment variables and/or .env file.
         *
         * Reads: KWTSMS_USERNAME, KWTSMS_PASSWORD, KWTSMS_SENDER_ID, KWTSMS_TEST_MODE, KWTSMS_LOG_FILE.
         * Environment variables take precedence over .env file values.
         */
        @JvmStatic
        fun fromEnv(envFile: String = ".env"): KwtSMS {
            val fileVars = EnvLoader.loadEnvFile(envFile)

            fun resolve(key: String, default: String = ""): String {
                return System.getenv(key)?.takeIf { it.isNotBlank() }
                    ?: fileVars[key]?.takeIf { it.isNotBlank() }
                    ?: default
            }

            val username = resolve("KWTSMS_USERNAME")
            val password = resolve("KWTSMS_PASSWORD")
            val senderId = resolve("KWTSMS_SENDER_ID", "KWT-SMS")
            val testMode = parseTestMode(resolve("KWTSMS_TEST_MODE", "0")) // was == "1" only, so true sent live
            val logFile = resolve("KWTSMS_LOG_FILE", "")

            return KwtSMS(
                username = username,
                password = password,
                senderId = senderId,
                testMode = testMode,
                logFile = logFile
            )
        }
    }

    private fun basePayload(): MutableMap<String, Any?> {
        return mutableMapOf(
            "username" to username,
            "password" to password
        )
    }

    // ──────────────────────────────────────────────
    // verify()
    // ──────────────────────────────────────────────

    /**
     * Test credentials and get balance. Never throws.
     */
    fun verify(): VerifyResult {
        return try {
            val response = ApiRequest.post("balance", basePayload(), logFile, userAgent)
            val result = response["result"]?.toString()

            if (result == "OK") {
                val available = asDouble(response["available"])
                val purchased = asDouble(response["purchased"])
                cachedBalance = available
                cachedPurchased = purchased
                VerifyResult(ok = true, balance = available)
            } else {
                val enriched = enrichError(response)
                val desc = enriched["description"]?.toString() ?: "Unknown error"
                val action = enriched["action"]?.toString()
                val errorMsg = if (action != null) "$desc $action" else desc
                VerifyResult(ok = false, error = errorMsg)
            }
        } catch (e: Exception) {
            VerifyResult(ok = false, error = e.message ?: "Unknown error")
        }
    }

    // ──────────────────────────────────────────────
    // balance()
    // ──────────────────────────────────────────────

    /**
     * Get current SMS credit balance.
     * Returns the live balance on success, or the cached value if the API call fails.
     * Returns null if no cached value exists and the API call fails.
     */
    fun balance(): Double? {
        return try {
            val response = ApiRequest.post("balance", basePayload(), logFile, userAgent)
            if (response["result"]?.toString() == "OK") {
                val available = asDouble(response["available"])
                val purchased = asDouble(response["purchased"])
                cachedBalance = available
                cachedPurchased = purchased
                available
            } else {
                cachedBalance
            }
        } catch (_: Exception) {
            cachedBalance
        }
    }

    // ──────────────────────────────────────────────
    // send()
    // ──────────────────────────────────────────────

    /**
     * Send an SMS to one or more phone numbers (comma-separated string).
     */
    fun send(mobile: String, message: String, sender: String? = null): SendResult {
        val phones = mobile.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return sendToPhones(phones, message, sender)
    }

    /**
     * Send an SMS to a list of phone numbers.
     */
    fun send(mobiles: List<String>, message: String, sender: String? = null): SendResult {
        return sendToPhones(mobiles, message, sender)
    }

    /**
     * Send with your own reference, so that a repeated call does not send the same SMS again.
     *
     * The reference stays in this process's memory and is never sent to the API. A repeat after OK or
     * UNKNOWN_OUTCOME returns the first result and sends nothing; while the first send runs it returns
     * SEND_IN_PROGRESS. After an API or network error the reference is free again.
     *
     * @param mobile one number, or several separated by commas (200 at most with a reference)
     * @param sender Sender ID, or null for the default
     * @param clientRef 1 to 128 characters, or null for none
     */
    fun send(mobile: String, message: String, sender: String? = null, clientRef: String?): SendResult {
        val phones = mobile.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return send(phones, message, sender, clientRef)
    }

    /** List form of the send with a client reference. */
    fun send(mobiles: List<String>, message: String, sender: String? = null, clientRef: String?): SendResult {
        if (clientRef != null && (clientRef.isEmpty() || clientRef.length > CLIENT_REF_MAX_LENGTH)) {
            return inputError("clientRef must be 1 to $CLIENT_REF_MAX_LENGTH characters. Nothing was sent.")
        }
        return sendToPhones(mobiles, message, sender, clientRef)
    }

    private fun inputError(description: String) = SendResult(
        result = "ERROR",
        code = "ERR_INVALID_INPUT",
        description = description,
        action = API_ERRORS["ERR_INVALID_INPUT"]
    )

    private fun sendToPhones(
        phones: List<String>,
        message: String,
        sender: String?,
        clientRef: String? = null
    ): SendResult {
        // Validate and normalize all phone numbers
        val validPhones = mutableListOf<String>()
        val invalidEntries = mutableListOf<InvalidEntry>()

        for (phone in phones) {
            val (valid, error, normalized) = PhoneUtils.validatePhoneInput(phone.toString())
            if (valid) {
                validPhones.add(normalized)
            } else {
                invalidEntries.add(InvalidEntry(input = phone, error = error ?: "Invalid phone number"))
            }
        }

        // Deduplicate valid numbers
        val deduplicated = PhoneUtils.deduplicatePhones(validPhones)

        // If no valid numbers remain, return error
        if (deduplicated.isEmpty()) {
            return SendResult(
                result = "ERROR",
                code = "ERR_INVALID_INPUT",
                description = "No valid phone numbers provided",
                action = API_ERRORS["ERR_INVALID_INPUT"],
                invalid = invalidEntries
            )
        }

        // Clean the message
        val cleanedMessage = MessageUtils.cleanMessage(message)
        if (cleanedMessage.isBlank()) {
            return SendResult(
                result = "ERROR",
                code = "ERR009",
                description = "Message is empty after cleaning",
                action = API_ERRORS["ERR009"],
                invalid = invalidEntries
            )
        }

        if (clientRef != null) {
            if (deduplicated.size > MAX_BATCH_SIZE) {
                return inputError("clientRef works with at most $MAX_BATCH_SIZE numbers per call. Nothing was sent.")
            }
            return sendWithClientRef(clientRef, deduplicated, cleanedMessage, sender, invalidEntries)
        }

        // If >200 numbers, use bulk send
        if (deduplicated.size > MAX_BATCH_SIZE) {
            val bulkResult = sendBulkInternal(deduplicated, cleanedMessage, sender, invalidEntries)
            // Convert BulkSendResult to SendResult for consistency
            // This shape has no per-batch list, so a lost batch must show here or it gets sent again.
            val lost = bulkResult.errors.firstOrNull { it.code == UNKNOWN_OUTCOME }
            return SendResult(
                result = bulkResult.result,
                msgId = bulkResult.msgIds.firstOrNull(),
                numbers = bulkResult.numbers,
                pointsCharged = bulkResult.pointsCharged,
                balanceAfter = bulkResult.balanceAfter,
                unixTimestamp = bulkResult.unixTimestamp,
                code = if (lost != null) UNKNOWN_OUTCOME else bulkResult.code,
                description = lost?.description ?: bulkResult.description,
                action = if (lost != null) UNKNOWN_OUTCOME_ACTION else bulkResult.action,
                invalid = bulkResult.invalid
            ).also {
                it.errors = bulkResult.errors
                it.blockedNumbers = bulkResult.blockedNumbers
            }
        }

        // Single batch send
        return sendSingleBatch(deduplicated, cleanedMessage, sender, invalidEntries)
    }

    /** SHA-256 of one send. The order of the numbers does not matter; they are already unique. */
    private fun contentHash(phones: List<String>, cleanedMessage: String, sender: String?): ByteArray {
        // JSON keeps the fields apart.
        val content = JsonUtils.toJson(
            linkedMapOf(
                "mobile" to phones.sorted(),
                "message" to cleanedMessage,
                "sender" to (sender ?: senderId),
                "test" to testMode
            )
        )
        return MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
    }

    private fun sendWithClientRef(
        clientRef: String,
        phones: List<String>,
        cleanedMessage: String,
        sender: String?,
        invalidEntries: List<InvalidEntry>
    ): SendResult {
        val hash = contentHash(phones, cleanedMessage, sender)
        synchronized(clientRefs) {
            val entry = clientRefs[clientRef]
            if (entry != null) {
                if (!entry.hash.contentEquals(hash)) {
                    return SendResult(
                        result = "ERROR",
                        code = "REFERENCE_REUSED",
                        description = "This client reference was already used for a different message.",
                        action = "Use a new reference for each new message.",
                        invalid = invalidEntries
                    )
                }
                val first = entry.result
                    ?: return SendResult(
                        result = "ERROR",
                        code = "SEND_IN_PROGRESS",
                        description = "A send with this clientRef is still running. Nothing was sent.",
                        action = "Wait for the first send to finish before you use this clientRef again.",
                        invalid = invalidEntries
                    )
                return first.copy(invalid = invalidEntries).also {
                    it.alreadySent = first.result == "OK"
                    it.blockedNumbers = first.blockedNumbers
                }
            }
            clientRefs[clientRef] = ClientRef(hash)
            // Drop the oldest finished ones; a running send keeps its reference.
            val oldest = clientRefs.values.iterator()
            while (clientRefs.size > CLIENT_REF_MAX_ENTRIES && oldest.hasNext()) {
                if (oldest.next().result != null) oldest.remove()
            }
        }

        var result: SendResult? = null
        try {
            return sendSingleBatch(phones, cleanedMessage, sender, invalidEntries).also { result = it }
        } finally {
            synchronized(clientRefs) {
                val done = result
                if (done != null && (done.result == "OK" || done.code == UNKNOWN_OUTCOME)) {
                    // Still there: a running reference is never dropped.
                    clientRefs[clientRef]?.result = done
                } else {
                    clientRefs.remove(clientRef)
                }
            }
        }
    }

    private fun sendSingleBatch(
        phones: List<String>,
        cleanedMessage: String,
        sender: String?,
        invalidEntries: List<InvalidEntry>
    ): SendResult {
        val payload = basePayload().apply {
            put("sender", sender ?: senderId)
            put("mobile", phones.joinToString(","))
            put("message", cleanedMessage)
            put("test", if (testMode) "1" else "0")
        }

        return try {
            val response = ApiRequest.post("send", payload, logFile, userAgent, baseUrl, timeoutMs)
            val result = response["result"]?.toString() ?: "ERROR"

            if (result == "OK") {
                val balanceAfter = asDouble(response["balance-after"])
                if (balanceAfter != null) {
                    cachedBalance = balanceAfter
                }
                SendResult(
                    result = "OK",
                    msgId = response["msg-id"]?.toString(),
                    numbers = asInt(response["numbers"]),
                    pointsCharged = asDouble(response["points-charged"]), // asInt -> asDouble
                    balanceAfter = balanceAfter,
                    unixTimestamp = asLong(response["unix-timestamp"]),
                    invalid = invalidEntries
                ).also { it.blockedNumbers = toStringList(response["blocked-numbers"]) }
            } else {
                val enriched = enrichError(response)
                SendResult(
                    result = "ERROR",
                    code = enriched["code"]?.toString(),
                    description = enriched["description"]?.toString(),
                    action = enriched["action"]?.toString(),
                    invalid = invalidEntries
                )
            }
        } catch (e: UnknownOutcomeException) {
            SendResult(
                result = "ERROR",
                code = UNKNOWN_OUTCOME,
                description = e.message,
                action = UNKNOWN_OUTCOME_ACTION,
                invalid = invalidEntries
            )
        } catch (e: Exception) {
            SendResult(
                result = "ERROR",
                description = e.message ?: "Unknown error",
                invalid = invalidEntries
            )
        }
    }

    // ──────────────────────────────────────────────
    // sendBulk()
    // ──────────────────────────────────────────────

    /**
     * Send SMS to a large list of phone numbers with automatic batching.
     * Numbers are split into batches of 200, with 0.5s delay between batches.
     * ERR013 (queue full) is retried up to 3 times with exponential backoff.
     */
    fun sendBulk(mobiles: List<String>, message: String, sender: String? = null): BulkSendResult {
        val validPhones = mutableListOf<String>()
        val invalidEntries = mutableListOf<InvalidEntry>()

        for (phone in mobiles) {
            val (valid, error, normalized) = PhoneUtils.validatePhoneInput(phone.toString())
            if (valid) {
                validPhones.add(normalized)
            } else {
                invalidEntries.add(InvalidEntry(input = phone, error = error ?: "Invalid phone number"))
            }
        }

        val deduplicated = PhoneUtils.deduplicatePhones(validPhones)

        if (deduplicated.isEmpty()) {
            return BulkSendResult(
                result = "ERROR",
                code = "ERR_INVALID_INPUT",
                description = "No valid phone numbers provided",
                invalid = invalidEntries
            )
        }

        val cleanedMessage = MessageUtils.cleanMessage(message)
        if (cleanedMessage.isBlank()) {
            return BulkSendResult(
                result = "ERROR",
                code = "ERR009",
                description = "Message is empty after cleaning",
                invalid = invalidEntries
            )
        }

        return sendBulkInternal(deduplicated, cleanedMessage, sender, invalidEntries)
    }

    private fun sendBulkInternal(
        phones: List<String>,
        cleanedMessage: String,
        sender: String?,
        invalidEntries: List<InvalidEntry>
    ): BulkSendResult {
        val batches = phones.chunked(MAX_BATCH_SIZE)
        val msgIds = mutableListOf<String>()
        val batchErrors = mutableListOf<BatchError>()
        val blocked = mutableListOf<String>()
        var totalNumbers = 0
        var totalPoints = 0.0 // Double, keep decimal credits
        var lastBalance: Double? = null
        var lastTimestamp: Long? = null
        var lastAction: String? = null

        for ((index, batch) in batches.withIndex()) {
            if (index > 0) {
                try {
                    Thread.sleep(BATCH_DELAY_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }

            val result = sendBatchWithRetry(batch, cleanedMessage, sender, index + 1)

            if (result.result == "OK") {
                result.msgId?.let { msgIds.add(it) }
                blocked.addAll(result.blockedNumbers)
                totalNumbers += result.numbers ?: 0
                totalPoints += result.pointsCharged ?: 0.0 // Double
                if (result.balanceAfter != null) lastBalance = result.balanceAfter
                if (result.unixTimestamp != null) lastTimestamp = result.unixTimestamp
            } else {
                batchErrors.add(
                    BatchError(
                        batch = index + 1,
                        code = result.code ?: "UNKNOWN",
                        description = result.description ?: "Unknown error"
                    )
                )
                if (result.action != null) lastAction = result.action
            }
        }

        val overallResult = when {
            batchErrors.isEmpty() -> "OK"
            batchErrors.size == batches.size -> "ERROR"
            else -> "PARTIAL"
        }

        // Nothing accepted and a batch in doubt: the top-level code must say so, or all get sent again.
        val lost = if (overallResult == "ERROR") batchErrors.firstOrNull { it.code == UNKNOWN_OUTCOME } else null

        return BulkSendResult(
            result = overallResult,
            bulk = true,
            batches = batches.size,
            numbers = totalNumbers,
            pointsCharged = totalPoints,
            balanceAfter = lastBalance,
            unixTimestamp = lastTimestamp,
            msgIds = msgIds,
            errors = batchErrors,
            invalid = invalidEntries,
            code = lost?.let { UNKNOWN_OUTCOME },
            description = lost?.description,
            action = if (lost != null) UNKNOWN_OUTCOME_ACTION else lastAction
        ).also { it.blockedNumbers = blocked }
    }

    private fun sendBatchWithRetry(
        phones: List<String>,
        cleanedMessage: String,
        sender: String?,
        batchNumber: Int
    ): SendResult {
        var lastResult: SendResult? = null

        for (attempt in 0..ERR013_RETRY_DELAYS.size) {
            val result = sendSingleBatch(phones, cleanedMessage, sender, emptyList())
            lastResult = result

            // Only retry on ERR013 (queue full)
            if (result.code != "ERR013" || attempt >= ERR013_RETRY_DELAYS.size) {
                return result
            }

            try {
                Thread.sleep(ERR013_RETRY_DELAYS[attempt])
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return result
            }
        }

        return lastResult ?: SendResult(
            result = "ERROR",
            description = "Retry exhausted for batch $batchNumber"
        )
    }

    // ──────────────────────────────────────────────
    // validate()
    // ──────────────────────────────────────────────

    /**
     * Validate phone numbers with the kwtSMS API.
     * Runs local validation first, then sends valid numbers to the API.
     */
    fun validate(phones: List<String>): ValidateResult {
        val validPhones = mutableListOf<String>()
        val rejected = mutableListOf<InvalidEntry>()

        for (phone in phones) {
            val (valid, error, normalized) = PhoneUtils.validatePhoneInput(phone.toString())
            if (valid) {
                validPhones.add(normalized)
            } else {
                rejected.add(InvalidEntry(input = phone, error = error ?: "Invalid phone number"))
            }
        }

        val deduplicated = PhoneUtils.deduplicatePhones(validPhones)

        if (deduplicated.isEmpty()) {
            return ValidateResult(
                rejected = rejected,
                error = "No valid phone numbers to validate"
            )
        }

        return try {
            val payload = basePayload().apply {
                put("mobile", deduplicated.joinToString(","))
            }
            val response = ApiRequest.post("validate", payload, logFile, userAgent)
            val result = response["result"]?.toString()

            if (result == "OK") {
                @Suppress("UNCHECKED_CAST")
                val mobile = response["mobile"] as? Map<String, Any?> ?: emptyMap()
                ValidateResult(
                    ok = toStringList(mobile["OK"]),
                    er = toStringList(mobile["ER"]),
                    nr = toStringList(mobile["NR"]),
                    rejected = rejected,
                    raw = response
                )
            } else {
                val enriched = enrichError(response)
                ValidateResult(
                    rejected = rejected,
                    error = enriched["description"]?.toString() ?: "Validation failed",
                    raw = response
                )
            }
        } catch (e: Exception) {
            ValidateResult(
                rejected = rejected,
                error = e.message ?: "Unknown error"
            )
        }
    }

    // ──────────────────────────────────────────────
    // senderIds()
    // ──────────────────────────────────────────────

    /**
     * List available sender IDs on this account.
     */
    fun senderIds(): SenderIdResult {
        return try {
            val response = ApiRequest.post("senderid", basePayload(), logFile, userAgent)
            val result = response["result"]?.toString() ?: "ERROR"

            if (result == "OK") {
                SenderIdResult(
                    result = "OK",
                    senderIds = toStringList(response["senderid"])
                )
            } else {
                val enriched = enrichError(response)
                SenderIdResult(
                    result = "ERROR",
                    code = enriched["code"]?.toString(),
                    description = enriched["description"]?.toString(),
                    action = enriched["action"]?.toString()
                )
            }
        } catch (e: Exception) {
            SenderIdResult(
                result = "ERROR",
                description = e.message ?: "Unknown error"
            )
        }
    }

    // ──────────────────────────────────────────────
    // coverage()
    // ──────────────────────────────────────────────

    /**
     * List active country prefixes on this account.
     */
    fun coverage(): CoverageResult {
        return try {
            val response = ApiRequest.post("coverage", basePayload(), logFile, userAgent)
            val result = response["result"]?.toString() ?: "ERROR"

            if (result == "OK") {
                CoverageResult(
                    result = "OK",
                    prefixes = toStringList(response["prefixes"])
                )
            } else {
                val enriched = enrichError(response)
                CoverageResult(
                    result = "ERROR",
                    code = enriched["code"]?.toString(),
                    description = enriched["description"]?.toString(),
                    action = enriched["action"]?.toString()
                )
            }
        } catch (e: Exception) {
            CoverageResult(
                result = "ERROR",
                description = e.message ?: "Unknown error"
            )
        }
    }

    // ──────────────────────────────────────────────
    // status()
    // ──────────────────────────────────────────────

    /**
     * Check the queue status of a sent message.
     */
    fun status(msgId: String): StatusResult {
        return try {
            val payload = basePayload().apply {
                put("msgid", msgId)
            }
            val response = ApiRequest.post("status", payload, logFile, userAgent)
            val result = response["result"]?.toString() ?: "ERROR"

            if (result == "OK") {
                StatusResult(
                    result = "OK",
                    status = response["status"]?.toString(),
                    statusDescription = response["description"]?.toString()
                )
            } else {
                val enriched = enrichError(response)
                StatusResult(
                    result = "ERROR",
                    code = enriched["code"]?.toString(),
                    description = enriched["description"]?.toString(),
                    action = enriched["action"]?.toString()
                )
            }
        } catch (e: Exception) {
            StatusResult(
                result = "ERROR",
                description = e.message ?: "Unknown error"
            )
        }
    }

    // ──────────────────────────────────────────────
    // deliveryReport()
    // ──────────────────────────────────────────────

    /**
     * Get delivery reports for a sent message (international numbers only).
     * Kuwait numbers do not support delivery reports.
     */
    fun deliveryReport(msgId: String): DeliveryReportResult {
        return try {
            val payload = basePayload().apply {
                put("msgid", msgId)
            }
            val response = ApiRequest.post("dlr", payload, logFile, userAgent)
            val result = response["result"]?.toString() ?: "ERROR"

            if (result == "OK") {
                @Suppress("UNCHECKED_CAST")
                val reportList = response["report"] as? List<Map<String, Any?>> ?: emptyList()
                val entries = reportList.map { entry ->
                    DeliveryReportEntry(
                        number = entry["Number"]?.toString() ?: "",
                        status = entry["Status"]?.toString() ?: ""
                    )
                }
                DeliveryReportResult(
                    result = "OK",
                    report = entries
                )
            } else {
                val enriched = enrichError(response)
                DeliveryReportResult(
                    result = "ERROR",
                    code = enriched["code"]?.toString(),
                    description = enriched["description"]?.toString(),
                    action = enriched["action"]?.toString()
                )
            }
        } catch (e: Exception) {
            DeliveryReportResult(
                result = "ERROR",
                description = e.message ?: "Unknown error"
            )
        }
    }

    // ──────────────────────────────────────────────
    // Helpers
    // ──────────────────────────────────────────────

    // internal (was private) so the unit test can call it
    internal fun asDouble(value: Any?): Double? {
        return when (value) {
            is Number -> value.toDouble()
            is String -> value.toDoubleOrNull()
            else -> null
        }
    }

    private fun asInt(value: Any?): Int? {
        return when (value) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull()
            else -> null
        }
    }

    private fun asLong(value: Any?): Long? {
        return when (value) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull()
            else -> null
        }
    }

    private fun toStringList(value: Any?): List<String> {
        return when (value) {
            is List<*> -> value.mapNotNull { it?.toString() }
            else -> emptyList()
        }
    }
}
