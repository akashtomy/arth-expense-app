package com.arth.core

import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.io.Json
import com.arth.core.io.LedgerCodec
import com.arth.core.mail.EmailGate
import com.arth.core.mail.Gmail
import com.arth.core.mail.HtmlText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Base64

private fun at(day: Int, h: Int, m: Int = 0) = Time.at(LocalDate.of(2026, 12, day), h, m)
private fun b64(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))

/** A Gmail API `messages.get?format=full` response, built the way Gmail shapes it. */
private fun gmailJson(
    id: String, from: String, subject: String, receivedAt: Long,
    html: String? = null, plain: String? = null, auth: String? = "mx.google.com; dkim=pass; spf=pass; dmarc=pass",
    labels: List<String> = listOf("INBOX", "CATEGORY_UPDATES"),
): String {
    val parts = mutableListOf<Map<String, Any?>>()
    if (plain != null) parts += mapOf("partId" to "0", "mimeType" to "text/plain", "filename" to "", "body" to mapOf("size" to plain.length.toLong(), "data" to b64(plain)))
    if (html != null) parts += mapOf("partId" to "1", "mimeType" to "text/html", "filename" to "", "body" to mapOf("size" to html.length.toLong(), "data" to b64(html)))
    val headers = mutableListOf(
        mapOf("name" to "From", "value" to from),
        mapOf("name" to "Subject", "value" to subject),
    )
    if (auth != null) headers.add(0, mapOf("name" to "Authentication-Results", "value" to auth))
    return Json.encode(
        mapOf(
            "id" to id, "threadId" to id, "labelIds" to labels, "snippet" to "", "internalDate" to receivedAt.toString(),
            "payload" to mapOf("partId" to "", "mimeType" to "multipart/alternative", "filename" to "", "headers" to headers,
                "body" to mapOf("size" to 0L), "parts" to parts),
        )
    )
}

private val HDFC_UPI_HTML = """
<html><head><style>td{font-family:Arial}</style></head><body>
<table><tr><td>Dear Customer,</td></tr>
<tr><td>Rs.1250.00 has been debited from account **4521 to VPA rameshkirana@okicici RAMESH KIRANA STORE on 09-12-26.
Your UPI transaction reference number is 634512987654.</td></tr>
<tr><td>If you did not authorize this transaction, please report it immediately by calling 18002586161 or SMS BLOCK UPI to 7308080808.</td></tr>
<tr><td>Warm Regards,<br>HDFC Bank</td></tr>
<tr><td>Never share your OTP, PIN or password with anyone. Your credit card payment is due on 18 Dec. Get up to 10% cashback offer!</td></tr>
</table></body></html>
"""

class MailTest {
    @Test fun decodesHtmlGmailMessage() {
        val m = Gmail.parseMessage(gmailJson("m1", "HDFC Bank InstaAlerts <alerts@hdfcbank.net>", "❗ You have done a UPI txn. Check details!", at(9, 18, 12), html = HDFC_UPI_HTML))!!
        assertEquals("m1", m.id)
        assertEquals(at(9, 18, 12), m.receivedAt)
        assertTrue(m.body.contains("Rs.1250.00 has been debited"))
        assertFalse(m.body.contains("font-family"))
        assertEquals("alerts@hdfcbank.net", EmailGate.addressOf(m.from))
        assertEquals("HDFC Bank", EmailGate.institution(m.from))
    }

    @Test fun bankFooterDoesNotLeakIntoPaymentText() {
        val m = Gmail.parseMessage(gmailJson("m1", "HDFC Bank InstaAlerts <alerts@hdfcbank.net>", "UPI txn", at(9, 18, 12), html = HDFC_UPI_HTML))!!
        val e = Gmail.toRawEvent(m)!!
        assertEquals(Source.EMAIL, e.source)
        assertFalse(e.text.contains("OTP"))
        assertFalse(e.text.contains("due on"))
        assertFalse(e.text.startsWith("Dear"))
    }

    @Test fun bankEmailBecomesPayment() {
        val m = Gmail.parseMessage(gmailJson("m1", "HDFC Bank InstaAlerts <alerts@hdfcbank.net>", "UPI txn", at(9, 18, 12), html = HDFC_UPI_HTML))!!
        val r = Pipeline.ingest(LedgerState(), Gmail.toRawEvent(m)!!)
        val t = (r.outcome as Pipeline.Outcome.Added).txn
        assertEquals(125000L, t.amountPaise)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(Channel.UPI, t.channel)
        assertEquals("rameshkirana@okicici", t.vpa)
        assertEquals("634512987654", t.reference)
        assertEquals(setOf(Source.EMAIL), t.sources)
        assertEquals("HDFC Bank", r.state.accounts.single().institution)
        assertEquals("4521", r.state.accounts.single().last4)
    }

    @Test fun smsAndEmailForSamePaymentAreOneEntry() {
        var s = LedgerState()
        s = Pipeline.ingest(s, RawEvent(Source.SMS, "VM-HDFCBK-S", "Sent Rs.1250.00 From HDFC Bank A/C *4521 To RAMESH KIRANA STORE On 09/12/26 Ref 634512987654", at(9, 18, 10))).state
        val m = Gmail.parseMessage(gmailJson("m1", "alerts@hdfcbank.net", "UPI txn", at(9, 18, 52), html = HDFC_UPI_HTML))!!
        val r = Pipeline.ingest(s, Gmail.toRawEvent(m)!!)
        assertTrue(r.outcome is Pipeline.Outcome.Merged)
        assertEquals(1, r.state.txns.size)
        assertEquals(setOf(Source.SMS, Source.EMAIL), r.state.txns[0].sources)
    }

    @Test fun emailWithoutReferenceMergesWithSmsHoursLater() {
        var s = LedgerState()
        s = Pipeline.ingest(s, RawEvent(Source.SMS, "AD-ICICIT-S", "INR 2,400.00 spent using ICICI Bank Card XX9087 on 09-Dec-26 on TANISHQ. Avl Limit: INR 1,52,000.00", at(9, 13, 5))).state
        val plain = "Dear Customer,\nYour ICICI Bank Credit Card XX9087 has been used for a transaction of INR 2,400.00 on Dec 09, 2026 at 01:05:11. Info: TANISHQ.\nThe Available Credit Limit on your card is INR 1,52,000.00.\nIn case you have not done this transaction, please call 18001080."
        val m = Gmail.parseMessage(gmailJson("m2", "ICICI Bank <credit_cards@icicibank.com>", "Transaction alert for your ICICI Bank Credit Card", at(9, 15, 40), plain = plain))!!
        val r = Pipeline.ingest(s, Gmail.toRawEvent(m)!!)
        assertTrue("expected merge, got ${r.outcome}", r.outcome is Pipeline.Outcome.Merged)
        assertEquals(1, r.state.txns.size)
    }

    @Test fun rereadingTheSameEmailAddsNothing() {
        val m = Gmail.parseMessage(gmailJson("m1", "alerts@hdfcbank.net", "UPI txn", at(9, 18, 12), html = HDFC_UPI_HTML))!!
        val s = Pipeline.ingest(LedgerState(), Gmail.toRawEvent(m)!!).state
        val again = Pipeline.ingest(s, Gmail.toRawEvent(m)!!)
        assertTrue(again.outcome is Pipeline.Outcome.Ignored)
        assertEquals(1, again.state.txns.size)
    }

    @Test fun lookAlikeDomainsAndFailedAuthAreNotRead() {
        assertNull(EmailGate.institution("HDFC Bank <alerts@hdfcbank-alerts.com>"))
        assertNull(EmailGate.institution("alerts@hdfcbank.net.secure-login.co"))
        assertEquals("HDFC Bank", EmailGate.institution("alerts@mailers.hdfcbank.net"))
        val spoof = Gmail.parseMessage(gmailJson("m3", "alerts@hdfcbank.net", "UPI txn", at(9, 10), html = HDFC_UPI_HTML,
            auth = "mx.google.com; dkim=fail; spf=fail; dmarc=fail (p=REJECT)"))!!
        assertNull(Gmail.toRawEvent(spoof))
        val spam = Gmail.parseMessage(gmailJson("m4", "alerts@hdfcbank.net", "UPI txn", at(9, 10), html = HDFC_UPI_HTML, labels = listOf("SPAM")))!!
        assertNull(Gmail.toRawEvent(spam))
        val other = RawEvent(Source.EMAIL, "deals@shop.example", "Rs.500 debited from your account", at(9, 10))
        assertTrue(Pipeline.ingest(LedgerState(), other).outcome is Pipeline.Outcome.Ignored)
    }

    @Test fun bankPromotionsAndStatementsAreIgnored() {
        val promo = RawEvent(Source.EMAIL, "offers@hdfcbank.net", "Get up to 10% cashback offer on your HDFC Bank Credit Card. Apply now.", at(9, 10))
        assertTrue(Pipeline.ingest(LedgerState(), promo).outcome is Pipeline.Outcome.Ignored)
        val stmt = RawEvent(Source.EMAIL, "estatement@icicibank.com", "Your e-statement for card XX9087 is ready. Total amount due Rs 8,940.00, due date 18-Dec-26.", at(9, 10))
        assertTrue(Pipeline.ingest(LedgerState(), stmt).outcome is Pipeline.Outcome.Ignored)
    }

    @Test fun amountOnlyInSubjectIsStillRead() {
        val m = Gmail.parseMessage(gmailJson("m5", "SBI <donotreply.sbiatm@alerts.sbi.co.in>", "Rs.2000.00 withdrawn from A/c XX3310 at ATM", at(9, 11),
            plain = "Dear Customer, Your A/c XX3310 is debited at ATM S1AW000123 on 09Dec26. Regards, SBI"))!!
        val e = Gmail.toRawEvent(m)!!
        assertTrue(e.text.contains("Rs.2000.00"))
        val t = (Pipeline.ingest(LedgerState(), e).outcome as Pipeline.Outcome.Added).txn
        assertEquals(200000L, t.amountPaise)
        assertEquals(Channel.ATM, t.channel)
    }

    @Test fun balanceEmailUpdatesAccount() {
        var s = Pipeline.ingest(LedgerState(), RawEvent(Source.SMS, "JD-SBIUPI-S", "Dear UPI user A/C X3310 debited by 200.0 on date 08Dec26 trf to SHARMA TEA Refno 634512000001", at(8, 9))).state
        val r = Pipeline.ingest(s, RawEvent(Source.EMAIL, "alerts@sbi.co.in", "The available balance in your A/c XX3310 is Rs 62,140.00 as on 09-12-2026.", at(9, 8)))
        assertTrue(r.outcome is Pipeline.Outcome.BalanceUpdated)
        s = r.state
        assertEquals(6214000L, s.accounts.single { it.last4 == "3310" }.lastBalancePaise)
    }

    @Test fun searchQueryAndListParsing() {
        val q = Gmail.query(at(1, 0), at(10, 0))
        assertTrue(q.startsWith("from:(hdfcbank.net OR "))
        assertTrue(q.contains("after:${at(1, 0) / 1000}"))
        assertTrue(q.contains("before:${at(10, 0) / 1000}"))
        assertTrue(Gmail.listUrl(q, null).startsWith("https://gmail.googleapis.com/gmail/v1/users/me/messages?maxResults=100&q=from%3A%28"))
        val page = Gmail.parseList("""{"messages":[{"id":"a1","threadId":"t1"},{"id":"a2","threadId":"t2"}],"nextPageToken":"NEXT","resultSizeEstimate":2}""")
        assertEquals(listOf("a1", "a2"), page.ids)
        assertEquals("NEXT", page.nextPageToken)
        assertEquals(Gmail.Page(emptyList(), null), Gmail.parseList("""{"resultSizeEstimate":0}"""))
        assertEquals("me@gmail.com", Gmail.parseProfileEmail("""{"emailAddress":"Me@gmail.com","messagesTotal":10}"""))
        assertEquals("Request had invalid authentication credentials.", Gmail.errorMessage("""{"error":{"code":401,"message":"Request had invalid authentication credentials.","status":"UNAUTHENTICATED"}}"""))
    }

    @Test fun onlyGmailApiUrlsAreAllowed() {
        assertTrue(Gmail.isAllowedUrl(Gmail.profileUrl()))
        assertTrue(Gmail.isAllowedUrl(Gmail.messageUrl("18c2a")))
        assertTrue(Gmail.isAllowedUrl(Gmail.listUrl(Gmail.query(0, null), "tok")))
        assertFalse(Gmail.isAllowedUrl("http://gmail.googleapis.com/gmail/v1/users/me/profile"))
        assertFalse(Gmail.isAllowedUrl("https://example.com/gmail/v1/users/me/profile"))
        assertFalse(Gmail.isAllowedUrl("https://gmail.googleapis.com.evil.io/gmail/v1/users/me/profile"))
        assertFalse(Gmail.isAllowedUrl("https://user@gmail.googleapis.com/gmail/v1/users/me/profile"))
        assertFalse(Gmail.isAllowedUrl("https://gmail.googleapis.com/upload/gmail/v1/users/me/messages/send"))
    }

    @Test fun htmlEntitiesAndRupeeSign() {
        assertEquals("₹ 500 & more", HtmlText.toText("<p>&#8377;&nbsp;500 &amp; more</p>"))
        assertEquals("₹500", HtmlText.toText("<span>&#x20B9;500</span>"))
    }

    @Test fun emailAccountsSurviveSaveAndLoad() {
        val s = LedgerState(settings = Settings(emailAccounts = listOf(
            EmailAccount("me@gmail.com", 100, lastSyncAt = 200, emailsRead = 12),
            EmailAccount("work@gmail.com", 300, needsReconnect = true, lastError = "Access expired"),
        )))
        val back = LedgerCodec.decode(LedgerCodec.encode(s))
        assertEquals(s.settings.emailAccounts, back.settings.emailAccounts)
        assertNotNull(back.settings)
    }
}
