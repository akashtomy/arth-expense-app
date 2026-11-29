package com.arth.core

import com.arth.core.parse.NotificationParser
import com.arth.core.parse.SenderGate
import com.arth.core.parse.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    @Test fun parsesIndianAmounts() {
        assertEquals(1_25_000_50L, Money.parseToPaise("1,25,000.50"))
        assertEquals(50_000L, Money.parseToPaise("Rs.500"))
        assertEquals(150_000L, Money.parseToPaise("INR 1500.00"))
        assertEquals(240_000L, Money.parseToPaise("2400.0"))
        assertNull(Money.parseToPaise("abc"))
    }

    @Test fun formatsWithIndianGrouping() {
        assertEquals("₹1,12,000", Money.format(1_12_000_00))
        assertEquals("₹999", Money.format(999_00))
        assertEquals("−₹48,000", Money.format(-48_000_00))
        assertEquals("+₹1,000", Money.format(1_000_00, sign = true))
        assertEquals("₹1,00,00,000", Money.format(1_00_00_000_00))
        assertEquals("₹1.2 L", Money.compact(1_20_000_00))
    }
}

class SmsParserTest {
    @Test fun hdfcUpiDebit() {
        val p = SmsParser.parse("Sent Rs.500.00 From HDFC Bank A/C *4521 To RAMESH On 28/11/26 Ref 433812345678 Not You? Call 18002586161", "HDFC Bank")!!
        assertEquals(50_000L, p.amountPaise)
        assertEquals(Direction.DEBIT, p.direction)
        assertEquals("4521", p.accountLast4)
        assertEquals("Ramesh", p.payee)
        assertEquals("433812345678", p.reference)
        assertEquals(Channel.UPI, p.channel)
        assertTrue(p.confidence >= 0.75)
    }

    @Test fun sbiUpiDebitWithoutCurrencySymbol() {
        val p = SmsParser.parse("Dear UPI user A/C X3310 debited by 2400.0 on date 28Nov26 trf to RAMESH K Refno 433812345678. If not u? call 1800111109. -SBI", "SBI")!!
        assertEquals(2_400_00L, p.amountPaise)
        assertEquals(Direction.DEBIT, p.direction)
        assertEquals("3310", p.accountLast4)
        assertEquals("Ramesh K", p.payee)
        assertEquals("433812345678", p.reference)
    }

    @Test fun iciciDebitWherePayeeIsCredited() {
        val p = SmsParser.parse("ICICI Bank Acct XX234 debited for Rs 2400.00 on 28-Nov-26; RAMESH K credited. UPI:433812345678. Call 18002662 for dispute.", "ICICI Bank")!!
        assertEquals(Direction.DEBIT, p.direction)
        assertEquals("Ramesh K", p.payee)
        assertEquals("433812345678", p.reference)
    }

    @Test fun cardSpendIgnoresAvailableLimit() {
        val p = SmsParser.parse("INR 649.00 spent on ICICI Bank Card XX9087 on 15-Nov-26 at NETFLIX. Avl Lmt: INR 1,20,000.00. To dispute, call 18002662.", "ICICI Bank")!!
        assertEquals(649_00L, p.amountPaise)
        assertEquals(Channel.CARD, p.channel)
        assertEquals("9087", p.accountLast4)
        assertEquals("Netflix", p.payee)
        assertNull(p.balancePaise)
    }

    @Test fun axisUpiPathNarration() {
        val p = SmsParser.parse("INR 1,250.00 debited A/c no. XX3310 28-11-26, 18:10:22 UPI/P2M/433812345678/RAMESH KIRANA Not you? SMS BLOCKUPI Cust ID to 919951860002", "Axis Bank")!!
        assertEquals(1_250_00L, p.amountPaise)
        assertEquals("Ramesh Kirana", p.payee)
        assertEquals("433812345678", p.reference)
    }

    @Test fun salaryCreditWithBalance() {
        val p = SmsParser.parse("Rs.1,12,000.00 credited to HDFC Bank A/c XX4521 on 01-11-26 by NEFT from ACME TECH PVT LTD SALARY. Avl Bal Rs.1,45,210.55", "HDFC Bank")!!
        assertEquals(1_12_000_00L, p.amountPaise)
        assertEquals(Direction.CREDIT, p.direction)
        assertEquals(1_45_210_55L, p.balancePaise)
        assertEquals("Acme Tech Pvt Ltd Salary", p.payee)
        assertEquals(Channel.NEFT, p.channel)
    }

    @Test fun kotakToVpa() {
        val p = SmsParser.parse("Sent Rs.312.00 from Kotak Bank AC X1234 to uber@axisbank on 28-11-26.UPI Ref 433812345678.", null)!!
        assertEquals("uber@axisbank", p.vpa)
        assertEquals("Kotak Bank", p.institution)
        assertEquals("1234", p.accountLast4)
    }

    @Test fun atmWithdrawal() {
        val p = SmsParser.parse("Rs.5000.00 withdrawn at ATM from A/c XX4521 on 20-11-26. Avl Bal Rs.40,000.00", "HDFC Bank")!!
        assertEquals(Channel.ATM, p.channel)
        assertEquals(Direction.DEBIT, p.direction)
    }

    @Test fun noAmountMeansNoTransaction() {
        assertNull(SmsParser.parse("Your account statement is ready", "HDFC Bank"))
    }
}

class SenderGateTest {
    @Test fun readsDltHeaders() {
        val i = SenderGate.inspect("VM-HDFCBK-S")
        assertEquals("HDFC Bank", i.institution)
        assertEquals('S', i.suffix)
        assertTrue(SenderGate.inspect("+919876543210").isPhoneNumber)
        assertTrue(SenderGate.inspect("AD-AMAZON-P").isPromotional)
    }

    @Test fun dropsOtpFailedAndReminders() {
        assertEquals(SenderGate.Verdict.DROP, SenderGate.verdict("VM-HDFCBK-S", "123456 is your OTP for txn of Rs 500. Do not share it with anyone."))
        assertEquals(SenderGate.Verdict.DROP, SenderGate.verdict("VM-HDFCBK-S", "Your transaction of Rs.500 at AMAZON has failed."))
        assertEquals(SenderGate.Verdict.DROP, SenderGate.verdict("VM-ICICIT-S", "Payment of Rs 18,450 is due on 18-Dec-26 for your card. Minimum amount due Rs 920."))
    }

    @Test fun creditFromMobileNumberGoesToScamCheck() {
        assertEquals(SenderGate.Verdict.CHECK_FOR_SCAM, SenderGate.verdict("+919876543210", "Rs.5000 credited to your account by mistake, please return"))
        assertEquals(SenderGate.Verdict.TRANSACTION, SenderGate.verdict("VM-HDFCBK-S", "Rs.500 debited from A/c XX4521"))
    }
}

class NotificationParserTest {
    private val gpay = "com.google.android.apps.nbu.paisa.user"

    @Test fun googlePayPaid() {
        val p = NotificationParser.parse("₹486 paid to Swiggy", "", gpay)!!
        assertEquals(486_00L, p.amountPaise)
        assertEquals(Direction.DEBIT, p.direction)
        assertEquals("Swiggy", p.payee)
    }

    @Test fun phonePeReceived() {
        val p = NotificationParser.parse("Received ₹500 from Ramesh Kumar", "Money added to your bank account", "com.phonepe.app")!!
        assertEquals(Direction.CREDIT, p.direction)
        assertEquals("Ramesh Kumar", p.payee)
    }

    @Test fun personSentYou() {
        val p = NotificationParser.parse("Anil sent you ₹1,500", "", gpay)!!
        assertEquals(1_500_00L, p.amountPaise)
        assertEquals(Direction.CREDIT, p.direction)
        assertEquals("Anil", p.payee)
    }

    @Test fun ignoresPromotions() {
        assertNull(NotificationParser.parse("Win ₹100 cashback", "Pay any bill today and get rewards", gpay))
    }

    @Test fun allowListExcludesChatApps() {
        assertFalse(NotificationParser.isAllowed("com.whatsapp"))
        assertTrue(NotificationParser.isAllowed("com.phonepe.app"))
        assertNotNull(NotificationParser.kind("com.google.android.apps.messaging"))
    }
}
