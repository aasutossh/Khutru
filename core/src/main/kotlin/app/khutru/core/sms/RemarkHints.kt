package app.khutru.core.sms

import kotlinx.serialization.Serializable

@Serializable
enum class HintKind {
    /** Cash taken from an ATM: a transfer from the bank account to Cash. */
    ATM_WITHDRAWAL,
    /** Money sent to a wallet (eSewa, Khalti, IME Pay). A transfer when [TxnHint.reference] is one of the user's wallets. */
    WALLET_LOAD,
    /** Bank account paying a credit-card bill; [TxnHint.reference] holds the card's last digits. */
    CARD_PAYMENT,
    LOAN_INSTALLMENT,
    LOAN_INTEREST,
    /** Interbank / fund transfer (IBFT, CIPS, Fonepay, XFR...). Could be the user's own account or someone else's. */
    BANK_TRANSFER,
    QR_PAYMENT,
    /** A payment whose type is unknown but which carries the user's own note. */
    PAYMENT,
}

@Serializable
data class TxnHint(
    val kind: HintKind,
    /** Wallet or bank named in the remarks, e.g. "eSewa", "SIDDHARTHA". */
    val counterparty: String? = null,
    /** Wallet id, card last digits, etc. */
    val reference: String? = null,
    /** The user's own note typed at payment time, e.g. "taxi dai". */
    val note: String? = null,
    /** Merchant name when the remarks carry one (QR payments). */
    val merchant: String? = null,
)

/** Reads bank narrations from Nepali banks. Rules are conservative: unknown text gives null. */
object RemarkHints {
    private val RE = RegexOption.IGNORE_CASE
    private val WALLETS = """(eSewa|Khalti|IME\s*Pay|IMEPay)"""

    private val MOS_WALLET = Regex("""^MOS/$WALLETS/([0-9]+)(?:/(.*))?$""", RE)
    private val LOAD_WALLET = Regex("""Load\s*$WALLETS(?:\s*/\s*([0-9]+))?""", RE)
    private val CARD_PMT = Regex("""Credit\s*Card\s*(?:PMT|Payment)\s*:?\s*[0-9X*#]*?([0-9]{4})\b""", RE)
    private val ATM = Regex("""^CWDR\b|\bATM\b""", RE)
    // Banks that take an EMI as two debits send one SMS for the principal and one for the interest.
    private val INSTALLMENT = Regex("""Install?ment\s+Recovery|Principal\s+Recovery|Loan\s+Principal|\bEMI\b""", RE)
    private val INTEREST = Regex("""Interest\s+Recovery|\bInt\.?\s+Recovery|Loan\s+Interest""", RE)
    private val QR = Regex("""^QR\s*PAYMENT[-\s]*[A-Za-z0-9]*\s*,\s*(.+)$""", RE)
    private val XFR_FROM = Regex("""\bXFR\s+(?:From|To)\s+([A-Za-z][A-Za-z ]*)""", RE)
    /** Siddhartha-style "Fund Trf to RAM SHARMA-khaja" / "Fund Trf frm RAM SHARMA-rent": who, then the sender's note. */
    private val FUND_TRF = Regex("""\bFund\s+(?:Trf|Transfer)\s+(?:frm|from|to)\s+(?:A/C\s+)?([A-Za-z][^-\n]*?)\s*(?:-\s*(.*?))?\s*$""", RE)
    /** "NPS/pappa": a Nepal Payment System transfer with the user's note. */
    private val NPS = Regex("""^NPS/\s*(.*)$""", RE)
    /** A Nepali bank's SWIFT code (e.g. ADBLNPKA, JBBLNPKA) in the remarks: an interbank transfer. */
    private val BANK_CODE = Regex("""\b([A-Z]{4})NPKA\b""")
    private val TRANSFER = Regex("""^(?:FPY|IBFT|CIPS|LAW|XFR|FT)\b|:IBFT:|\bFonepay\b""", RE)

    /** User note after an account-number-like prefix: "23496881Gb4G,chamal" -> "chamal". */
    private val TRAILING_NOTE = Regex("""^[A-Za-z0-9]{8,},\s*(.+)$""")

    /**
     * The built-in recognitions, shown in the app as templates the user can switch off (Rules → Built-in
     * recognition). [example] is a bank remark it catches.
     */
    enum class Builtin(val title: String, val example: String) {
        WALLET_LOAD("Wallet top-up → transfer to the wallet", "Load eSewa / 9841…"),
        CARD_PAYMENT("Credit card bill payment → transfer to the card", "Credit Card PMT 4321"),
        ATM("ATM withdrawal → transfer to Cash", "ATM / CWDR"),
        LOAN_INTEREST("Loan interest → the loan's interest", "Interest Recovery, Loan Interest"),
        LOAN_INSTALLMENT("Loan principal or EMI → the loan's repayment", "Principal Recovery, Installment Recovery, EMI"),
        QR_PAYMENT("QR payment → the shop's name as the title", "QR PAYMENT-…, SHOP"),
        BANK_TRANSFER("Bank transfer → names who it was from or to", "FPY, IBFT, CIPS, XFR From …"),
        NOTE("Your note after the account number → the title", "23496881…, chamal"),
    }

    /** Built-ins the user switched off (by enum name); set by the app from its settings. */
    @Volatile var disabled: Set<String> = emptySet()
    private fun on(b: Builtin) = b.name !in disabled

    fun classify(remarks: String?, merchant: String? = null): TxnHint? {
        val r = remarks?.trim().orEmpty()
        val m = merchant?.trim().orEmpty()

        if (on(Builtin.WALLET_LOAD)) {
            MOS_WALLET.find(r)?.let { g ->
                return TxnHint(HintKind.WALLET_LOAD, wallet(g.groupValues[1]), g.groupValues[2], g.groupValues[3].trim().ifEmpty { null })
            }
            LOAD_WALLET.find(r)?.let { g ->
                return TxnHint(HintKind.WALLET_LOAD, wallet(g.groupValues[1]), g.groupValues[2].ifEmpty { null })
            }
            if (m.isNotEmpty() && Regex("""^$WALLETS$""", RE).matches(m)) return TxnHint(HintKind.WALLET_LOAD, wallet(m))
        }
        if (on(Builtin.CARD_PAYMENT)) CARD_PMT.find(r)?.let { return TxnHint(HintKind.CARD_PAYMENT, reference = it.groupValues[1]) }
        if (on(Builtin.ATM) && ATM.containsMatchIn(r)) return TxnHint(HintKind.ATM_WITHDRAWAL)
        if (on(Builtin.LOAN_INTEREST) && INTEREST.containsMatchIn(r)) return TxnHint(HintKind.LOAN_INTEREST)
        if (on(Builtin.LOAN_INSTALLMENT) && INSTALLMENT.containsMatchIn(r)) return TxnHint(HintKind.LOAN_INSTALLMENT)
        if (on(Builtin.QR_PAYMENT)) QR.find(r)?.let { return TxnHint(HintKind.QR_PAYMENT, merchant = it.groupValues[1].trim()) }
        if (on(Builtin.BANK_TRANSFER)) {
            XFR_FROM.find(r)?.let { return TxnHint(HintKind.BANK_TRANSFER, counterparty = it.groupValues[1].trim()) }
            FUND_TRF.find(r)?.let { g ->
                return TxnHint(HintKind.BANK_TRANSFER, counterparty = g.groupValues[1].trim(), note = g.groupValues[2].trim().ifEmpty { null })
            }
            if (TRANSFER.containsMatchIn(r)) return TxnHint(HintKind.BANK_TRANSFER)
            NPS.find(r)?.let { return TxnHint(HintKind.BANK_TRANSFER, note = it.groupValues[1].trim().ifEmpty { null }) }
            BANK_CODE.find(r)?.let { return TxnHint(HintKind.BANK_TRANSFER, counterparty = it.groupValues[1] + "NPKA") }
        }
        if (on(Builtin.NOTE)) TRAILING_NOTE.find(r)?.let { return TxnHint(HintKind.PAYMENT, note = it.groupValues[1].trim()) }
        return null
    }

    private fun wallet(raw: String): String = when (raw.lowercase().replace(" ", "")) {
        "esewa" -> "eSewa"
        "khalti" -> "Khalti"
        else -> "IME Pay"
    }
}
