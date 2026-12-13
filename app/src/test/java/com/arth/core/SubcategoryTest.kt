package com.arth.core

import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.engine.TxnQuery
import com.arth.core.io.LedgerCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class SubcategoryTest {
    init { Categories.register(emptyList()); Subcategories.register(emptyList()) }

    private fun at(d: Int, h: Int = 12) = Time.at(LocalDate.of(2026, 12, d), h, 0)
    private fun ingest(s: LedgerState, text: String, time: Long) = Pipeline.ingest(s, RawEvent(Source.SMS, "VM-HDFCBK-S", text, time))
    private fun debit(s: LedgerState, payee: String, rs: Int, d: Int) =
        ingest(s, "Sent Rs.$rs.00 From HDFC Bank A/C x4521 To $payee On ${"%02d".format(d)}/12/26 Ref 5${d}1234${rs}", at(d)).state

    @Test fun guessesWithinTheCategoryOnly() {
        assertEquals("bills.electricity", Subcategories.guess("bills", "BESCOM bill payment"))
        assertEquals("bills.broadband", Subcategories.guess("bills", "Airtel Xstream Fiber"))
        assertEquals("bills.mobile", Subcategories.guess("bills", "Airtel prepaid recharge"))
        assertEquals("bills.dth", Subcategories.guess("bills", "Tata Play DTH"))
        assertEquals("dining.delivery", Subcategories.guess("dining", "SWIGGY"))
        assertEquals("groceries.quick", Subcategories.guess("groceries", "Swiggy Instamart"))
        assertNull(Subcategories.guess("transport", "Swiggy"))
        // Short words match whole words only.
        assertNull(Subcategories.guess("dining", "Steam games"))
    }

    @Test fun newPaymentsGetASubcategoryAndFiltersUseIt() {
        var s = debit(LedgerState(), "BESCOM", 1450, 3)
        s = debit(s, "AIRTEL PREPAID RECHARGE", 299, 4)
        val bills = s.txns.filter { it.categoryId == "bills" }
        assertEquals(setOf("bills.electricity", "bills.mobile"), bills.map { it.subcategoryId }.toSet())
        val r = TxnQuery.run(s, TxnQuery.Filter(YearMonth.of(2026, 12), categories = setOf("bills")))
        assertEquals(2, r.subcategories.size)
        val only = TxnQuery.run(s, TxnQuery.Filter(YearMonth.of(2026, 12), categories = setOf("bills"), subcategory = "bills.electricity"))
        assertEquals(1, only.count)
    }

    @Test fun personCanSetCustomSubcategoryAndItIsRemembered() {
        var s = debit(LedgerState(), "RAMESH KUMAR", 800, 5)
        val id = s.txns.single().id
        s = LedgerOps.confirm(s, id, "bills", always = false)
        assertEquals("", s.txn(id)!!.subcategoryId)
        val (s2, subId) = LedgerOps.addSubcategory(s, "bills", "Newspaper", "📰")
        s = LedgerOps.setSubcategory(s2, id, subId, always = true)
        assertEquals(subId, s.txn(id)!!.subcategoryId)
        // Next month's payment to the same person follows the rule.
        s = debit(s, "RAMESH KUMAR", 800, 20)
        assertTrue(s.txns.all { it.subcategoryId == subId })
        // Survives saving.
        val back = LedgerCodec.decode(LedgerCodec.encode(s))
        assertEquals("Newspaper", back.customSubcategories.single().name)
        assertEquals(subId, back.rules.single().subcategoryId)
        // Removing it clears it from payments.
        val gone = LedgerOps.removeSubcategory(back, subId)
        assertTrue(gone.txns.all { it.subcategoryId == "" })
    }

    @Test fun changingCategoryResetsAStaleSubcategory() {
        var s = debit(LedgerState(), "BESCOM", 1450, 3)
        val id = s.txns.single().id
        s = LedgerOps.confirm(s, id, "household", always = false)
        assertEquals("", s.txn(id)!!.subcategoryId)
        val filled = LedgerOps.fillSubcategories(s.copy(txns = s.txns.map { it.copy(subcategoryId = null, categoryId = "bills") }))
        assertEquals("bills.electricity", filled.txns.single().subcategoryId)
    }

    @Test fun accountsCanBeRenamedAndRemoved() {
        var (s, id) = LedgerOps.addAccount(LedgerState(), "Pluxee", AccountType.MEAL_CARD, "", 50000, at(1))
        assertEquals("", s.account(id)!!.last4)
        s = LedgerOps.updateAccount(s, id, "Pluxee", AccountType.MEAL_CARD, "", "Lunch card")
        assertEquals("Lunch card", LedgerCodec.decode(LedgerCodec.encode(s)).account(id)!!.nickname)
        s = LedgerOps.removeAccount(s, id)
        assertTrue(s.accounts.isEmpty())
    }
}
