package com.example.command

import java.util.Calendar

enum class CommandAction {
    NONE,
    STOP_ALL,
    REPEAT_LAST,
}

enum class CommandId(val displayTitleFa: String) {
    GREETING("سلام"),
    HELP("راهنما"),
    STOP("توقف"),
    REPEAT("تکرار کن"),
    TIME("ساعت چنده"),
    DEVICE_STATUS("وضعیت دستگاه"),
    UNKNOWN("نامشخص"),
}

data class DeviceDiagnosticsSnapshot(
    val deviceModel: String,
    val androidVersion: String,
    val abi: String,
    val batteryPercent: Int?,
    val isCharging: Boolean,
    val modelsReady: Boolean,
    val missingModelsCount: Int,
    val isAirplaneOrOffline: Boolean,
    val availableRamMb: Long? = null,
)

data class CommandExecutionContext(
    val nowCalendar: Calendar = Calendar.getInstance(),
    val lastAssistantResponse: String? = null,
    val deviceDiagnostics: DeviceDiagnosticsSnapshot? = null,
)

data class CommandResponse(
    val commandId: CommandId,
    val normalizedInput: String,
    val spokenResponseFa: String,
    val action: CommandAction = CommandAction.NONE,
)

interface PersianCommandHandler {
    val id: CommandId
    fun matches(normalizedQuery: String, compactQuery: String): Boolean
    fun execute(normalizedQuery: String, context: CommandExecutionContext): CommandResponse
}

class PersianCommandProcessor(
    customHandlers: List<PersianCommandHandler> = emptyList()
) {
    private val handlers = mutableListOf<PersianCommandHandler>()

    init {
        handlers += listOf(
            StopCommandHandler(),
            GreetingCommandHandler(),
            HelpCommandHandler(),
            RepeatCommandHandler(),
            TimeCommandHandler(),
            DeviceStatusCommandHandler(),
        )
        handlers += customHandlers
    }

    fun registerHandler(handler: PersianCommandHandler) {
        handlers += handler
    }

    fun process(rawInput: String, context: CommandExecutionContext = CommandExecutionContext()): CommandResponse {
        val normalized = normalizePersianText(rawInput)
        if (normalized.isEmpty()) {
            return CommandResponse(
                commandId = CommandId.UNKNOWN,
                normalizedInput = "",
                spokenResponseFa = "صدایی دریافت نشد. لطفاً دوباره صحبت کنید یا یکی از فرمان‌های راهنما را بگویید.",
            )
        }

        val compact = normalized.replace("\u200C", "").replace(" ", "")

        for (handler in handlers) {
            if (handler.matches(normalized, compact)) {
                return handler.execute(normalized, context)
            }
        }

        return CommandResponse(
            commandId = CommandId.UNKNOWN,
            normalizedInput = normalized,
            spokenResponseFa = "فرمان «$normalized» را متوجه نشدم. می‌توانید بگویید راهنما، ساعت چنده، یا وضعیت دستگاه.",
        )
    }

    companion object {
        private val DIACRITICS_REGEX = Regex("[\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")
        private val PUNCTUATION_REGEX = Regex("[\\p{Punct}؟،؛«»…‌ـ]+(?<=\\s)|[\\p{Punct}؟،؛«»…]+")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val MULTI_ZWNJ_REGEX = Regex("\u200C+")

        /**
         * Normalizes Arabic/Persian character variants, digits, whitespace, punctuation, and ZWNJ.
         */
        fun normalizePersianText(input: String): String {
            if (input.isBlank()) return ""
            val sb = StringBuilder(input.length)
            for (ch in input) {
                val mapped = when (ch) {
                    '\u064A', '\u0649', '\u0626', '\u06CC' -> '\u06CC' // Arabic Yeh / Alef Maksura -> Persian Yeh (ی)
                    '\u0643', '\u06AA' -> '\u06A9' // Arabic Kaf -> Persian Kaf (ک)
                    '\u0629' -> '\u0647' // Teh Marbuta -> Heh (ه)
                    '\u0623', '\u0625', '\u0671' -> '\u0627' // Alef variants -> Alef (ا)
                    '\u0624' -> '\u0648' // Waw with Hamza -> Waw (و)
                    '\u0660', '\u06F0' -> '0'
                    '\u0661', '\u06F1' -> '1'
                    '\u0662', '\u06F2' -> '2'
                    '\u0663', '\u06F3' -> '3'
                    '\u0664', '\u06F4' -> '4'
                    '\u0665', '\u06F5' -> '5'
                    '\u0666', '\u06F6' -> '6'
                    '\u0667', '\u06F7' -> '7'
                    '\u0668', '\u06F8' -> '8'
                    '\u0669', '\u06F9' -> '9'
                    '\u200D', '\u200E', '\u200F', '\uFEFF' -> ' ' // strip directionality/ZWJ noise
                    else -> ch
                }
                sb.append(mapped)
            }

            return sb.toString()
                .replace(DIACRITICS_REGEX, "")
                .replace(MULTI_ZWNJ_REGEX, "\u200C")
                .replace(" \u200C", " ")
                .replace("\u200C ", " ")
                .replace(Regex("[؟،؛«»….,!?:;\"'()\\[\\]{}/\\\\]+"), " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
        }

        fun formatTimePersianWords(calendar: Calendar): String {
            val hour = calendar.get(Calendar.HOUR_OF_DAY)
            val minute = calendar.get(Calendar.MINUTE)
            val hourWords = intToPersianWords(hour)
            return if (minute == 0) {
                "ساعت $hourWords دقیق است."
            } else {
                val minWords = intToPersianWords(minute)
                "ساعت $hourWords و $minWords دقیقه است."
            }
        }

        fun intToPersianWords(value: Int): String {
            if (value == 0) return "صفر"
            if (value < 0) return "منفی ${intToPersianWords(-value)}"

            val ones = arrayOf(
                "", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه",
                "ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده"
            )
            val tens = arrayOf(
                "", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود"
            )
            val hundreds = arrayOf(
                "", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد"
            )

            fun threeDigitsToWords(n: Int): String {
                val sub = mutableListOf<String>()
                var r = n
                if (r >= 100) {
                    sub += hundreds[(r / 100).coerceAtMost(9)]
                    r %= 100
                }
                if (r in 1..19) {
                    sub += ones[r]
                } else if (r >= 20) {
                    sub += tens[r / 10]
                    if (r % 10 != 0) {
                        sub += ones[r % 10]
                    }
                }
                return sub.joinToString(" و ")
            }

            val parts = mutableListOf<String>()
            val millions = value / 1_000_000
            val thousands = (value % 1_000_000) / 1_000
            val remainder = value % 1_000

            if (millions > 0) {
                parts += "${threeDigitsToWords(millions)} میلیون"
            }
            if (thousands > 0) {
                parts += if (thousands == 1) "هزار" else "${threeDigitsToWords(thousands)} هزار"
            }
            if (remainder > 0) {
                parts += threeDigitsToWords(remainder)
            }
            return parts.joinToString(" و ")
        }
    }
}

private class GreetingCommandHandler : PersianCommandHandler {
    override val id: CommandId = CommandId.GREETING

    override fun matches(normalizedQuery: String, compactQuery: String): Boolean {
        val phrases = listOf("سلام", "درود", "سلامعلیکم", "سلامآوایار", "صبحبخیر", "عصربخیر", "شببخیر")
        return phrases.any { compactQuery == it || normalizedQuery.startsWith("سلام ") || compactQuery.startsWith("سلام") && compactQuery.length <= 14 }
    }

    override fun execute(normalizedQuery: String, context: CommandExecutionContext): CommandResponse {
        return CommandResponse(
            commandId = id,
            normalizedInput = normalizedQuery,
            spokenResponseFa = "سلام! من آوایار هستم، دستیار صوتی کاملاً آفلاین شما. چطور می‌توانم کمکتان کنم؟"
        )
    }
}

private class HelpCommandHandler : PersianCommandHandler {
    override val id: CommandId = CommandId.HELP

    override fun matches(normalizedQuery: String, compactQuery: String): Boolean {
        return compactQuery in setOf("راهنما", "کمک", "دستورات", "فرمانها", "چیکارمیکنی") ||
            normalizedQuery.contains("راهنما")
    }

    override fun execute(normalizedQuery: String, context: CommandExecutionContext): CommandResponse {
        return CommandResponse(
            commandId = id,
            normalizedInput = normalizedQuery,
            spokenResponseFa = "فرمان‌های فعال کاملاً آفلاین من عبارتند از: سلام، راهنما، ساعت چنده، وضعیت دستگاه، تکرار کن و توقف."
        )
    }
}

private class StopCommandHandler : PersianCommandHandler {
    override val id: CommandId = CommandId.STOP

    override fun matches(normalizedQuery: String, compactQuery: String): Boolean {
        return compactQuery in setOf("توقف", "ساکت", "بسه", "کافیه", "لغو", "خاموش") ||
            normalizedQuery == "متوقف شو" || normalizedQuery == "قطع کن"
    }

    override fun execute(normalizedQuery: String, context: CommandExecutionContext): CommandResponse {
        return CommandResponse(
            commandId = id,
            normalizedInput = normalizedQuery,
            spokenResponseFa = "متوقف شد.",
            action = CommandAction.STOP_ALL
        )
    }
}

private class RepeatCommandHandler : PersianCommandHandler {
    override val id: CommandId = CommandId.REPEAT

    override fun matches(normalizedQuery: String, compactQuery: String): Boolean {
        return compactQuery in setOf("تکرارکن", "تکرار", "دوبارهبگو", "بگودوباره", "چيگفتی", "چیگفتی") ||
            normalizedQuery.contains("تکرار کن")
    }

    override fun execute(normalizedQuery: String, context: CommandExecutionContext): CommandResponse {
        val last = context.lastAssistantResponse?.takeIf { it.isNotBlank() }
        val response = if (last != null) {
            last
        } else {
            "هنوز پاسخی برای تکرار وجود ندارد. لطفاً ابتدا فرمانی مثل سلام یا ساعت چنده بدهید."
        }
        return CommandResponse(
            commandId = id,
            normalizedInput = normalizedQuery,
            spokenResponseFa = response,
            action = if (last != null) CommandAction.REPEAT_LAST else CommandAction.NONE
        )
    }
}

private class TimeCommandHandler : PersianCommandHandler {
    override val id: CommandId = CommandId.TIME

    override fun matches(normalizedQuery: String, compactQuery: String): Boolean {
        return compactQuery in setOf("ساعتچنده", "ساعت", "الانچندساعته", "چندساعته", "ساعتچنداست") ||
            normalizedQuery.contains("ساعت چند")
    }

    override fun execute(normalizedQuery: String, context: CommandExecutionContext): CommandResponse {
        val spoken = PersianCommandProcessor.formatTimePersianWords(context.nowCalendar)
        return CommandResponse(
            commandId = id,
            normalizedInput = normalizedQuery,
            spokenResponseFa = spoken
        )
    }
}

private class DeviceStatusCommandHandler : PersianCommandHandler {
    override val id: CommandId = CommandId.DEVICE_STATUS

    override fun matches(normalizedQuery: String, compactQuery: String): Boolean {
        return compactQuery in setOf("وضعیتدستگاه", "وضعیت", "گزارشدستگاه", "حالتدستگاه") ||
            normalizedQuery.contains("وضعیت دستگاه")
    }

    override fun execute(normalizedQuery: String, context: CommandExecutionContext): CommandResponse {
        val diag = context.deviceDiagnostics
        val text = if (diag == null) {
            "دستگاه در حالت کاملاً آفلاین و آماده پردازش محلی است."
        } else {
            val batteryPart = diag.batteryPercent?.let { pct ->
                val pctWords = PersianCommandProcessor.intToPersianWords(pct)
                if (diag.isCharging) "باتری $pctWords درصد و در حال شارژ است." else "باتری $pctWords درصد است."
            } ?: "وضعیت باتری در دسترس نیست."
            val modelPart = if (diag.modelsReady) {
                "تمامی مدل‌های آفلاین آماده هستند."
            } else {
                "تعداد ${PersianCommandProcessor.intToPersianWords(diag.missingModelsCount)} فایل مدل هنوز وارد نشده است."
            }
            val ramPart = diag.availableRamMb?.let { mb ->
                " حافظه آزاد ${PersianCommandProcessor.intToPersianWords(mb.toInt())} مگابایت است."
            } ?: ""
            "وضعیت دستگاه: اندروید ${diag.androidVersion}، معماری ${diag.abi}، حالت کاملاً آفلاین بدون دسترسی شبکه فعال است. $batteryPart$ramPart $modelPart"
        }
        return CommandResponse(
            commandId = id,
            normalizedInput = normalizedQuery,
            spokenResponseFa = text
        )
    }
}
