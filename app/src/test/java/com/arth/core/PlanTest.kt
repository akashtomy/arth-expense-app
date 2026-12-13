package com.arth.core

import com.arth.core.engine.BudgetEngine
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Overview
import com.arth.core.engine.Pipeline
import com.arth.core.engine.Time
import com.arth.core.engine.TxnQuery
import com.arth.core.io.LedgerCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

private fun at(m: Int, d: Int, h: Int = 12) = Time.at(LocalDate.of(2026, m, d), h, 0)

class PlanTest {
    init { Categories.register(emptyList()) }

    private fun ingest(s: LedgerState, sender: String, text: String, time: Long) = Pipeline.ingest(s, RawEvent(Source.SMS, sender, text, time))

    @Test fun pluxeeSpendGoesToMealCardAsFood() {
        val r = ingest(LedgerState(), "VM-PLUXEE-S", "Rs. 240.00 spent on your Pluxee Card ending 5521 at CHAAYOS on 10-12-2026. Avl bal Rs. 1,760.00", at(12, 10))
        val t = (r.outcome as Pipeline.Outcome.Added).txn
        assertEquals(24000L, t.amountPaise)
        assertEquals("dining", t.categoryId)
        val acc = r.state.accounts.single()
        assertEquals(AccountType.MEAL_CARD, acc.type)
        assertEquals("Pluxee", acc.institution)
        assertEquals(176000L, acc.lastBalancePaise)
    }

    @Test fun pluxeeTopUpIsMealAllowanceAndBalanceStaysApart() {
        var s = ingest(LedgerState(), "AD-PLUXEE-S", "Your Pluxee Meal card ending 5521 has been credited with Rs 2,200.00 by your employer. Avl bal Rs 3,960.00", at(12, 1)).state
        s = ingest(s, "VM-HDFCBK-S", "Your A/c XX4521 is credited with Rs.1,12,000.00 on 01-12-26 by NEFT SALARY ACME PVT LTD. Avl Bal Rs.1,40,000.00", at(12, 1, 9)).state
        val top = s.txns.single { it.amountPaise == 220000L }
        assertEquals("meal_allowance", top.categoryId)
        val o = Overview.build(s, YearMonth.of(2026, 12), at(12, 10))
        assertEquals(1, o.balances.size)
        assertEquals(14000000L, o.totalBalancePaise)
        assertEquals(396000L, o.mealCards.single().estimatedPaise)
    }

    @Test fun realPluxeeTopUpWithoutCardNumber() {
        // The user's own message (13 Dec 2026): no card number, balance at the end.
        val top = "Your Pluxee Card has been successfully credited with Rs.8800 towards  Meal Wallet on Fri Dec 11 2026 01:19:49. Your current Meal Wallet balance is Rs.14372.46."
        var r = ingest(LedgerState(), "VM-PLUXEE-S", top, at(12, 11, 1))
        val t = (r.outcome as Pipeline.Outcome.Added).txn
        assertEquals(880000L, t.amountPaise)
        assertEquals("meal_allowance", t.categoryId)
        assertEquals(TxnStatus.CONFIRMED, t.status)
        assertEquals("Pluxee top-up", t.payee)
        assertEquals(Channel.WALLET, t.channel)
        val card = r.state.accounts.single()
        assertEquals(AccountType.MEAL_CARD, card.type)
        assertEquals(1437246L, card.lastBalancePaise)
        // A spend later goes to the same meal card even without a card number (wording guessed from the top-up).
        val spend = "Your Pluxee Card has been successfully debited with Rs.250 at ZOMATO towards Meal Wallet on Sat Dec 12 2026 13:05:10. Your current Meal Wallet balance is Rs.14122.46."
        r = ingest(r.state, "VM-PLUXEE-S", spend, at(12, 12, 13))
        val s2 = (r.outcome as Pipeline.Outcome.Added).txn
        assertEquals("Zomato", s2.payee)
        assertEquals("dining", s2.categoryId)
        assertEquals(card.id, s2.accountId)
        assertEquals(1, r.state.accounts.size)
        assertEquals(1412246L, r.state.accounts.single().lastBalancePaise)
        assertEquals(1412246L, Overview.mealBalances(r.state, at(12, 13)).single().estimatedPaise)
        assertTrue(Overview.build(r.state, YearMonth.of(2026, 12), at(12, 13)).balances.isEmpty())
    }

    @Test fun paymentsTabFiltersByMonthKindAndCategory() {
        var s = LedgerState()
        s = LedgerOps.addManual(s, 50000, Direction.DEBIT, "Swiggy", "dining", at(12, 3))
        s = LedgerOps.addManual(s, 120000, Direction.DEBIT, "DMart", "groceries", at(12, 3, 18))
        s = LedgerOps.addManual(s, 30000, Direction.DEBIT, "Zomato", "dining", at(12, 5))
        s = LedgerOps.addManual(s, 9900000, Direction.CREDIT, "Acme", "salary", at(12, 1))
        s = LedgerOps.addManual(s, 70000, Direction.DEBIT, "Swiggy", "dining", at(11, 28))
        val all = TxnQuery.run(s, TxnQuery.Filter(YearMonth.of(2026, 12)))
        assertEquals(4, all.count)
        assertEquals(200000L, all.spentPaise)
        assertEquals(9900000L, all.receivedPaise)
        assertEquals(listOf(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 1)), all.groups.map { it.date })
        val dining = TxnQuery.run(s, TxnQuery.Filter(YearMonth.of(2026, 12), TxnQuery.Kind.SPENT, setOf("dining")))
        assertEquals(2, dining.count)
        assertEquals(80000L, dining.spentPaise)
        // Chips still list every spending category of the month.
        assertEquals(setOf("dining", "groceries"), dining.categories.map { it.categoryId }.toSet())
        assertEquals(1, TxnQuery.run(s, TxnQuery.Filter(YearMonth.of(2026, 12), text = "dmart")).count)
    }

    @Test fun budgetSuggestionShowsWhatChangesAndWhy() {
        var s = LedgerState(budgets = listOf(Budget("dining", 500000), Budget("shopping", 300000), Budget("groceries", 600000)))
        for (m in 9..11) {
            s = LedgerOps.addManual(s, 410000, Direction.DEBIT, "Swiggy", "dining", at(m, 10))
            s = LedgerOps.addManual(s, 812000, Direction.DEBIT, "DMart", "groceries", at(m, 12))
            s = LedgerOps.addManual(s, 220000, Direction.DEBIT, "Uber", "transport", at(m, 14))
        }
        val sug = BudgetEngine.suggest(s, at(12, 9))
        assertTrue(sug.explanation.contains("Sep, Oct, Nov"))
        val by = sug.changes.associateBy { it.categoryId }
        assertEquals(BudgetEngine.ChangeKind.LOWER, by.getValue("dining").kind)
        assertEquals(450000L, by.getValue("dining").suggestedPaise)
        assertEquals(500000L, by.getValue("dining").currentPaise)
        assertEquals(BudgetEngine.ChangeKind.RAISE, by.getValue("groceries").kind)
        assertEquals(850000L, by.getValue("groceries").suggestedPaise)
        assertEquals(BudgetEngine.ChangeKind.ADD, by.getValue("transport").kind)
        assertEquals(BudgetEngine.ChangeKind.REMOVE, by.getValue("shopping").kind)
        assertEquals("Average ₹4,100 a month", by.getValue("dining").basis)
        // Apply only the ones the person ticked.
        val applied = LedgerOps.applyBudgetChanges(s, listOf(by.getValue("transport"), by.getValue("shopping")))
        assertEquals(setOf("dining", "groceries", "transport"), applied.budgets.map { it.categoryId }.toSet())
        assertEquals(500000L, applied.budgets.single { it.categoryId == "dining" }.plannedPaise)
    }

    @Test fun customCategoriesAreSavedUsedAndRemoved() {
        var (s, id) = LedgerOps.addCategory(LedgerState(), "Pet care", CategoryGroup.WANT, 0xFF257DE0)
        assertEquals("c_pet_care", id)
        assertTrue(Categories.debitChoices.any { it.id == id })
        s = LedgerOps.setBudget(s, id, 200000)
        s = LedgerOps.addManual(s, 90000, Direction.DEBIT, "Heads Up For Tails", id, at(12, 4))
        assertEquals(90000L, BudgetEngine.summary(s, YearMonth.of(2026, 12)).byCategory[id])
        Categories.register(emptyList())
        val back = LedgerCodec.decode(LedgerCodec.encode(s))
        assertEquals("Pet care", Categories.name(id))
        assertEquals(0xFF257DE0, back.customCategories.single().colorArgb)
        // Same name again does not create a duplicate.
        assertEquals(id, LedgerOps.addCategory(back, "pet care", CategoryGroup.WANT, null).second)
        val removed = LedgerOps.removeCategory(back, id)
        assertEquals("other", removed.txns.single().categoryId)
        assertTrue(removed.budgets.isEmpty())
        assertFalse(Categories.exists(id))
    }

    @Test fun manualMealCardAndMovingAPaymentOntoIt() {
        var (s, cardId) = LedgerOps.addAccount(LedgerState(), "Pluxee", AccountType.MEAL_CARD, "xx5521", 150000, at(12, 1))
        s = LedgerOps.addManual(s, 32000, Direction.DEBIT, "Office cafe", "dining", at(12, 2))
        val id = s.txns.single().id
        s = LedgerOps.moveToAccount(s, id, cardId)
        assertEquals(cardId, s.txns.single().accountId)
        assertEquals("5521", s.accounts.single().last4)
        assertEquals(118000L, Overview.mealBalances(s, at(12, 3)).single().estimatedPaise)
    }
}
