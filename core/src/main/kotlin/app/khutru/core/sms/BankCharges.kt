package app.khutru.core.sms

/** Kinds of bank charges tracked separately, so a year's transfer or ATM charges can be totalled. */
enum class ChargeKind(val label: String) {
    TRANSFER("Transfer charge"),
    ATM("ATM charge"),
    CARD("Card fee"),
    OTHER("Bank charge"),
}

/** A debit that seems to include a charge: [principal] went to the payee, [charge] to the bank. */
data class ChargeSplit(val principal: Long, val charge: Long, val kind: ChargeKind)

/**
 * Bank charges in Nepali bank SMS. Banks debit a transfer and its charge together, so sending Rs 7,100 by connectIPS
 * shows "Debited by NPR 7,108.00". Charges are small fixed amounts (Rs 3, 5, 8, 10, 15, 20, 25), so a transfer whose
 * amount is a round hundred plus one of them most likely carries one. It is only a suggestion: the editor shows it
 * and the user can turn it off.
 */
object BankCharges {
    /** Charges in paisa that banks and Fonepay/connectIPS add on top of a transfer. */
    val COMMON_CHARGES: List<Long> = listOf(3, 5, 8, 10, 15, 20, 25).map { it * 100L }

    private val CHARGE_WORDS = Regex("""\b(charges?|fees?|commission|levy|service\s*chg)\b""", RegexOption.IGNORE_CASE)
    private val ATM = Regex("""\bATM\b|CWDR""", RegexOption.IGNORE_CASE)
    private val CARD = Regex("""\bcard\b|annual|renewal|issuance""", RegexOption.IGNORE_CASE)
    private val TRANSFER = Regex("""\b(IPS|CIPS|IBFT|fund\s*transfer|transfer|fonepay|XFR|FT)\b""", RegexOption.IGNORE_CASE)

    /** Remark kinds where a charge may be added on top of the amount sent. */
    private val TRANSFER_LIKE = setOf(HintKind.BANK_TRANSFER, HintKind.PAYMENT)

    /**
     * Suggests splitting a debit into what was sent and the charge, e.g. 7,108 → 7,100 + 8. Only for transfers to
     * other people or shops (not ATM, wallet loads, card or loan payments), whole-rupee amounts of at least Rs 100.
     */
    fun suggestSplit(amountMinor: Long, direction: Direction, hint: TxnHint?): ChargeSplit? {
        if (direction != Direction.DEBIT || hint?.kind !in TRANSFER_LIKE) return null
        return splitOf(amountMinor)
    }

    /** The charge in a round-hundred-plus-charge amount, whatever the remarks say (for a manual "includes a charge"). */
    fun splitOf(amountMinor: Long): ChargeSplit? {
        if (amountMinor < 100_00 || amountMinor % 100 != 0L) return null
        val over = amountMinor % 100_00
        if (over !in COMMON_CHARGES) return null
        return ChargeSplit(amountMinor - over, over, ChargeKind.TRANSFER)
    }

    /** A message that is itself a charge ("ATM withdrawal charge", "SMS banking fee"), or null. */
    fun chargeOf(remarks: String?): ChargeKind? {
        val r = remarks?.takeIf { CHARGE_WORDS.containsMatchIn(it) } ?: return null
        return when {
            ATM.containsMatchIn(r) -> ChargeKind.ATM
            CARD.containsMatchIn(r) -> ChargeKind.CARD
            TRANSFER.containsMatchIn(r) -> ChargeKind.TRANSFER
            else -> ChargeKind.OTHER
        }
    }
}
