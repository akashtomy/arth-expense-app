package com.arth.core

import com.arth.core.engine.Time
import com.arth.core.invest.CasParser
import com.arth.core.invest.Names
import com.arth.core.invest.SipLinker
import com.arth.core.io.LedgerCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

private val TWO_BROKERS = """
Central Depository Services (India) Limited
CONSOLIDATED ACCOUNT STATEMENT FOR THE PERIOD FROM 01-11-2026 TO 30-11-2026
CDSL Demat Account
DP Name : ZERODHA BROKING LIMITED BO ID : 1208160000000001
HOLDING STATEMENT AS ON 30-11-2026
ISIN Security Current Bal. Free Bal. Market Price Value
INE009A01021 INFOSYS LIMITED - EQUITY SHARES 10.000 -- 10.000 1,520.00 15,200.00
INF204KB14I2 NIPPON INDIA ETF NIFTY 50 BEES 60.000 -- 60.000 270.94 16,256.40
DP Name : GROWW INVEST TECH PRIVATE LIMITED BO ID : 1208870000000002
HOLDING STATEMENT AS ON 30-11-2026
INE009A01021 INFOSYS LIMITED - EQUITY SHARES 5.000 -- 5.000 1,520.00 7,600.00
INE040A01034 HDFC BANK LIMITED 8.000 -- 8.000 1,800.00 14,400.00
MUTUAL FUND UNITS HELD AS ON 30-11-2026
Scheme Name ISIN Folio No. Closing Bal. (Units) NAV (`) Cumulative Amount Invested (`) Valuation (`)
PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN - GROWTH INF879O01027 12345678/90 1,290.479 89.4221 1,05,000.00 1,15,397.50
TRANSACTION DETAILS FOR THE PERIOD
PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN - GROWTH ISIN : INF879O01027
06-Nov-2026 SIP Purchase 4,999.75 55.912 89.4221 1,290.479
06-Nov-2026 *** Stamp Duty *** 0.25
""".trimIndent()

class InvestTest {
    init { Categories.register(emptyList()); Subcategories.register(emptyList()) }

    private fun debit(id: String, payee: String, rs: Long, day: LocalDate) = Txn(
        id = id, accountId = "a1", amountPaise = rs * 100, direction = Direction.DEBIT, channel = Channel.OTHER,
        occurredAt = Time.at(day, 9, 0), payee = payee, vpa = null, reference = null, categoryId = "investments",
        status = TxnStatus.CONFIRMED, sources = setOf(Source.SMS), confidence = 1.0)

    @Test fun brokersFundHousesAndSameStockInTwoAccounts() {
        val p = CasParser.parse(TWO_BROKERS)
        val infy = p.holdings.filter { it.isin == "INE009A01021" }
        assertEquals(setOf("Zerodha", "Groww"), infy.map { it.account }.toSet())
        assertEquals("Groww", p.holdings.single { it.isin == "INE040A01034" }.account)
        assertEquals("Zerodha", p.holdings.single { it.isin == "INF204KB14I2" }.account)
        val ppfas = p.holdings.single { it.isin == "INF879O01027" }
        assertEquals("Parag Parikh", ppfas.amc)
        assertEquals(null, ppfas.account)
        assertEquals("Nippon India", p.holdings.single { it.isin == "INF204KB14I2" }.amc)
        val sip = p.txns.single()
        assertEquals(CasTxnKind.SIP, sip.kind)
        assertEquals(499975L, sip.amountPaise)
        assertEquals("INF879O01027", sip.isin)
    }

    @Test fun readableNames() {
        assertEquals("Infosys", Names.company("INFOSYS LIMITED - EQUITY SHARES"))
        assertEquals("HDFC Bank", Names.company("HDFC BANK LIMITED"))
        assertEquals("Parag Parikh Flexi Cap Fund" to "Direct · Growth", Names.scheme("PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN - GROWTH"))
        assertEquals("Zerodha", Names.broker("ZERODHA BROKING LIMITED"))
        assertEquals("Upstox", Names.broker("RKSV SECURITIES INDIA PRIVATE LIMITED"))
    }

    @Test fun sipPaymentsAreTracedToTheFund() {
        val now = Time.at(LocalDate.of(2026, 12, 14), 12, 0)
        var s = LedgerState(txns = listOf(
            debit("oct", "ICCL", 5000, LocalDate.of(2026, 10, 3)),
            debit("nov", "ICCL", 5000, LocalDate.of(2026, 11, 3)),
            debit("dec", "ICCL", 5000, LocalDate.of(2026, 12, 3)),
            debit("hdfc", "HDFC MUTUAL FUND", 2000, LocalDate.of(2026, 12, 5)),
        ))
        s = CasParser.apply(s, CasParser.parse(TWO_BROKERS), "CDSL CAS", now, now)
        val links = SipLinker.links(s)
        assertEquals(SipLinker.How.STATEMENT, links.getValue("nov").how)
        assertEquals("INF879O01027", links.getValue("nov").isin)
        assertEquals("Parag Parikh Flexi Cap Fund", links.getValue("dec").fundName)
        assertEquals(SipLinker.How.SAME_SIP, links.getValue("oct").how)
        assertEquals("HDFC", links.getValue("hdfc").amc)
        val sips = SipLinker.sips(s, now)
        val pp = sips.first { it.isin == "INF879O01027" }
        assertEquals(500000L, pp.monthlyPaise)
        assertEquals(3, pp.payments.size)
        assertEquals(3, pp.dayOfMonth)
        // Statement transactions are kept with the portfolio.
        assertEquals(s.portfolio, LedgerCodec.decode(LedgerCodec.encode(s)).portfolio)
        assertTrue(s.portfolio!!.txns.isNotEmpty())
    }
}
