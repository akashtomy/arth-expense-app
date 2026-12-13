package com.arth.core

import com.arth.core.invest.CasParser
import com.arth.core.io.LedgerCodec
import com.arth.core.mail.Gmail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Base64

/** Text as a PDF text extractor gives it: columns on one line, long names wrapped, folio numbers with slashes. */
private val CDSL_TEXT = """
CONSOLIDATED ACCOUNT STATEMENT (CAS) FOR SECURITIES HELD IN DEMAT FORM AND INVESTMENTS IN MUTUAL FUNDS
FOR THE PERIOD FROM 01-10-2026 TO 31-10-2026
Central Depository Services (India) Limited
A CUSTOMER
Consolidated Portfolio Valuation
CDSL Demat Accounts 31,563.50
Mutual Fund Folios 2,41,889.62
Total Portfolio Value 2,73,453.12
CDSL Demat Account
HOLDING STATEMENT AS ON 31-10-2026
ISIN Security Current Bal. Frozen Bal. Pledge Bal. Free Bal. Market Price / Face Value Value (`)
INE0LXG01040 ATHER ENERGY LIMITED - EQUITY SHARES 25.000 -- -- 25.000 612.30 15,307.50
INF204KB14I2 NIPPON INDIA ETF NIFTY 50 BEES 60.000 -- -- 60.000 270.94 16,256.40
Portfolio Value 31,563.90
MUTUAL FUND UNITS HELD AS ON 31-10-2026
Scheme Name ISIN Folio No. Closing Bal. (Units) NAV (`) Cumulative Amount Invested (`) Valuation (`) Unrealised Profit/(Loss) (`)
PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN -
GROWTH
INF879O01027 12345678/90 1,234.567 89.4521 1,00,000.00 1,10,435.58 10,435.58 14.25
MIRAE ASSET ELSS TAX SAVER FUND - DIRECT PLAN - GROWTH INF769K01DM9 7788990 2,950.120 44.6050 1,20,000.00 1,31,589.10 11,589.10 11.02
Grand Total 2,20,000.00 2,42,024.68
""".trimIndent()

private val CAMS_TEXT = """
Consolidated Account Statement
01-Apr-2026 To 30-Nov-2026
CAMS
Folio No: 1122334 / 55 PAN: XXXXX1234X KYC: OK
HDFC Mid-Cap Opportunities Fund - Direct Plan - Growth - ISIN: INF179K01XQ0(Advisor: DIRECT) Registrar : CAMS
Opening Unit Balance: 100.000
05-Oct-2026 Purchase - SIP 5,000.00 25.123 199.0208 125.123
05-Nov-2026 Purchase - SIP 5,000.00 24.567 203.5250 149.690
Closing Unit Balance: 149.690 NAV on 28-Nov-2026: INR 206.1100 Total Cost Value: 29,800.00 Market Value on 28-Nov-2026: INR 30,852.60
""".trimIndent()

class CasTest {
    @Test fun cdslStatementGivesDematAndFundHoldings() {
        val p = CasParser.parse(CDSL_TEXT)
        assertEquals("CDSL", p.issuer)
        assertEquals(LocalDate.of(2026, 10, 31), p.asOf)
        assertEquals(4, p.holdings.size)
        val ather = p.holdings.single { it.isin == "INE0LXG01040" }
        assertEquals(AssetType.EQUITY, ather.type)
        assertTrue(kotlin.math.abs(ather.units - 25.0) < 0.0001)
        assertEquals(1530750L, ather.valuePaise)
        assertTrue(ather.name.contains("ATHER ENERGY"))
        assertNull(ather.investedPaise)
        val bees = p.holdings.single { it.isin == "INF204KB14I2" }
        assertEquals(AssetType.ETF, bees.type)
        val ppfas = p.holdings.single { it.isin == "INF879O01027" }
        assertEquals(AssetType.MUTUAL_FUND, ppfas.type)
        assertTrue(kotlin.math.abs(ppfas.units - 1234.567) < 0.0001)
        assertEquals(11043558L, ppfas.valuePaise)
        assertEquals(10000000L, ppfas.investedPaise)
        assertTrue(ppfas.name.contains("PARAG PARIKH"))
        val elss = p.holdings.single { it.isin == "INF769K01DM9" }
        assertEquals(12000000L, elss.investedPaise)
        assertEquals(13158910L, elss.valuePaise)
    }

    @Test fun camsStatementUsesTheClosingBalanceNotATransaction() {
        val p = CasParser.parse(CAMS_TEXT)
        assertEquals("CAMS", p.issuer)
        val h = p.holdings.single()
        assertEquals("INF179K01XQ0", h.isin)
        assertTrue(kotlin.math.abs(h.units - 149.690) < 0.0001)
        assertEquals(3085260L, h.valuePaise)
        assertEquals(2980000L, h.investedPaise)
        assertTrue(h.name.contains("HDFC Mid-Cap"))
    }

    @Test fun statementsBuildHistoryAndOlderOnesDoNotReplaceNewer() {
        val now = System.currentTimeMillis()
        var s = CasParser.apply(LedgerState(), CasParser.parse(CDSL_TEXT), "CDSL CAS", now, now)
        val oct = s.portfolio!!
        assertEquals(4, oct.holdings.size)
        assertEquals(1, s.portfolioHistory.size)
        val older = CDSL_TEXT.replace("31-10-2026", "30-09-2026").replace("01-10-2026", "01-09-2026")
        s = CasParser.apply(s, CasParser.parse(older), "CDSL CAS", now, now)
        assertEquals(oct.asOf, s.portfolio!!.asOf)
        assertEquals(2, s.portfolioHistory.size)
        val back = LedgerCodec.decode(LedgerCodec.encode(s))
        assertEquals(s.portfolio, back.portfolio)
        assertEquals(s.portfolioHistory, back.portfolioHistory)
        assertEquals(22000000L, s.portfolio!!.investedPaise)
    }

    @Test fun gmailCasQueryAndAttachments() {
        val q = Gmail.casQuery(0)
        assertTrue(q.contains("cdslstatement.com"))
        assertTrue(q.contains("has:attachment"))
        val pdf = Base64.getUrlEncoder().withoutPadding().encodeToString("%PDF-1.7".toByteArray())
        val msg = """{"id":"m1","internalDate":"1794191073000","payload":{"mimeType":"multipart/mixed","headers":[],"parts":[
            {"mimeType":"text/html","filename":"","body":{"data":"PGI-"}},
            {"mimeType":"application/pdf","filename":"CAS_OCT2026.pdf","body":{"attachmentId":"ATT1","size":5000}}]}}"""
        val atts = Gmail.pdfAttachments(msg)
        assertEquals(1, atts.size)
        assertEquals("ATT1", atts.single().attachmentId)
        assertTrue(Gmail.isAllowedUrl(Gmail.attachmentUrl("m1", "ATT1")))
        assertEquals("%PDF-1.7", String(Gmail.attachmentBytes("""{"size":8,"data":"$pdf"}""")!!))
        assertNotNull(Gmail.decodeBytes(pdf))
    }
}
