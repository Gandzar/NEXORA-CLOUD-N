package com.nexoracloud.engine

enum class Sensitivity { AMAN, RAGU, SENSITIF }

data class SensitiveVerdict(val level: Sensitivity, val reason: String = "")

/** Menilai isi teks OCR berdasarkan konteks. Kotlin murni agar bisa diuji. */
object SensitiveClassifier {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val strong = listOf(
        rx("BEGIN [A-Z ]*PRIVATE KEY") to "Private key",
        rx("\\b(ghp_[A-Za-z0-9]{30,}|github_pat_\\w{30,}|AIza[\\w-]{30,}|sk-[\\w-]{20,}|AKIA[0-9A-Z]{16})") to "API key / token",
        rx("\\b\\d{8,10}:[\\w-]{35}") to "Token bot Telegram",
        rx("\\beyJ[\\w-]{10,}\\.[\\w-]{10,}\\.[\\w-]{10,}") to "Token login (JWT)",
        rx("\\b(seed phrase|recovery phrase|frasa pemulihan|recovery codes?|backup codes?|kode pemulihan)\\b") to "Kode pemulihan",
        rx("\\b(otp|kode verifikasi|verification code|kode otp)\\b[\\s\\S]{0,60}?\\b\\d{4,8}\\b") to "Kode OTP",
        rx("\\b\\d{4,8}\\b.{0,30}\\b(kode otp|kode verifikasi|verification code)\\b") to "Kode OTP",
        rx("\\bpin\\b( \\w+){0,2}\\s*([:=]|adalah|is)\\s*\\d{4,8}\\b") to "PIN",
        rx("\\bcvv\\b\\D{0,6}\\d{3,4}\\b") to "CVV kartu",
        rx("\\b(bukti transfer|transfer berhasil|transaksi berhasil|pembayaran berhasil|no\\.? rekening|nomor rekening)\\b") to "Data keuangan",
        rx("\\b(struk|kwitansi|receipt)\\b") to "Struk / kwitansi",
        rx("\\b(nik|ktp|npwp|paspor|passport|kartu keluarga)\\b[\\s\\S]{0,80}?\\d{6,}") to "Dokumen identitas",
    )

    private const val LABEL = "(password|passwd|passcode|pwd|kata sandi|sandi)"

    // Label diikuti pemisah dan nilai, atau nilai yang mengandung angka
    private val labelValue = rx("\\b$LABEL\\b( [\\w-]+){0,2}?\\s*([:=]|\\badalah\\b|\\bis\\b)\\s*[^\\s•*·●]{4,}")
    private val labelDigit = rx("\\b$LABEL\\b( wi-?fi)? +(?=\\S*\\d)(?=\\S*[A-Za-z])\\S{6,}")

    // Label di satu baris, nilainya di baris berikutnya
    private val nextLine = rx("\\b$LABEL\\b[ :]*\\n *(?=\\S*\\d)(?=\\S*[A-Za-z])\\S{6,} *(\\n|$)")

    private val uiPhrases = rx(
        "\\b(lupa|forgot|masukkan|enter|ubah|ganti|change|reset|buat|create|konfirmasi|confirm|tampilkan|show|simpan|save)( your| new| the)? +$LABEL( (anda|baru|kamu))?\\b"
    )
    private val bareLabel = rx("(?m)^ *$LABEL *:? *$")
    private val mention = rx("\\b$LABEL\\b")
    private val cardNumber = Regex("\\b(?:\\d[ -]?){12,18}\\d\\b")

    fun classify(text: String): SensitiveVerdict {
        if (text.isBlank()) return SensitiveVerdict(Sensitivity.AMAN)
        for ((pattern, reason) in strong) {
            if (pattern.containsMatchIn(text)) return SensitiveVerdict(Sensitivity.SENSITIF, reason)
        }
        if (cardNumber.findAll(text).any { luhn(it.value.filter(Char::isDigit)) }) {
            return SensitiveVerdict(Sensitivity.SENSITIF, "Nomor kartu")
        }
        val cleaned = uiPhrases.replace(text, " ")
        if (labelValue.containsMatchIn(cleaned) || labelDigit.containsMatchIn(cleaned)) {
            return SensitiveVerdict(Sensitivity.SENSITIF, "Kata sandi")
        }
        if (nextLine.containsMatchIn(cleaned)) return SensitiveVerdict(Sensitivity.RAGU, "Mungkin kata sandi")
        if (mention.containsMatchIn(bareLabel.replace(cleaned, " "))) {
            return SensitiveVerdict(Sensitivity.RAGU, "Menyebut kata sandi")
        }
        return SensitiveVerdict(Sensitivity.AMAN)
    }

    private fun luhn(digits: String): Boolean {
        if (digits.length !in 13..19 || digits.all { it == digits[0] }) return false
        var sum = 0
        digits.reversed().forEachIndexed { i, c ->
            var d = c - '0'
            if (i % 2 == 1) d = if (d * 2 > 9) d * 2 - 9 else d * 2
            sum += d
        }
        return sum % 10 == 0
    }
}
