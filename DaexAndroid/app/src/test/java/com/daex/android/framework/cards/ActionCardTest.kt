package com.daex.android.framework.cards

import com.daex.android.framework.Message
import com.daex.android.framework.cards.ActionCard.Choice
import com.daex.android.framework.cards.ActionCard.Kind
import com.daex.android.framework.cards.ActionCard.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionCardTest {

    private val sams = listOf(Choice("Sam Lee · 1", "1", "Sam Lee"), Choice("Sam Ortiz · 2", "2", "Sam Ortiz"))
    private val text =
        ActionCard("a", Kind.TEXT, "Which Sam?", choices = sams, choice = ActionCard.NO_CHOICE, text = "hi")

    @Test
    fun `cards survive being saved, and what can't be read is dropped`() {
        val cards =
            listOf(
                text,
                ActionCard("b", Kind.EVENT, "Dentist", "Tuesday", value = "17", state = State.DONE, outcome = "ok"),
                ActionCard("c", Kind.TIMER, "12 minutes", "check the oven", value = "720")
            )
        assertEquals(cards, ActionCard.fromJson(ActionCard.toJson(cards)))
        assertNull(ActionCard.toJson(emptyList()))
        listOf(null, "", "{", "[null]", """[{"id":"a","kind":"hologram","title":"x","state":"waiting"}]""").forEach {
            assertEquals(it, emptyList<ActionCard>(), ActionCard.fromJson(it))
        }
    }

    @Test
    fun `nobody is texted until it is clear who, and what`() {
        assertFalse(text.isComplete)
        assertEquals("Sam Ortiz", text.copy(choice = 1).about)
        assertTrue(text.copy(choice = 1).isComplete)
        assertFalse(text.copy(choice = 1, text = " ").isComplete)
        assertTrue(text.question.endsWith("Pick one on the card."))
    }

    @Test
    fun `the model reads what became of a card`() {
        val card = ActionCard("a", Kind.CALL, "Mom")
        fun read(state: State, outcome: String = "") =
            Message("m", "model", "", cards = listOf(card.copy(state = state, outcome = outcome))).text
        assertTrue(read(State.WAITING).contains("Not done yet"))
        assertEquals("(Started a call to Mom.)", read(State.DONE, "Started a call to Mom."))
        assertTrue(read(State.DISMISSED).contains("decided not to call Mom"))
        assertTrue(read(State.EXPIRED).contains("Not done"))
        assertEquals("hello", Message("m", "model", "hello").text)
    }

    @Test
    fun `an old card can't be confirmed, and an interrupted one isn't vouched for`() {
        val hour = 60 * 60 * 1000L
        val card = ActionCard("a", Kind.CALL, "Mom")
        assertEquals(State.WAITING, ActionCard.current(card, 0, hour, wasReloaded = true).state)
        assertEquals(State.EXPIRED, ActionCard.current(card, 0, hour + 1, wasReloaded = true).state)
        val cut = card.copy(state = State.WORKING)
        assertFalse(ActionCard.current(cut, 0, 1, wasReloaded = true).canAct)
        assertEquals(cut, ActionCard.current(cut, 0, 1, wasReloaded = false))
        val done = card.copy(state = State.DONE)
        assertEquals(done, ActionCard.current(done, 0, hour * 9, wasReloaded = true))
    }

    @Test
    fun `only a plain yes or no answers a card`() {
        listOf("yes", "Yes!", "yep, please", "send it", "Call her.", "go ahead", "start it").forEach {
            assertEquals(it, true, ActionCard.answerIn(it))
        }
        listOf("no", "No thanks", "cancel", "never mind", "don't").forEach {
            assertEquals(it, false, ActionCard.answerIn(it))
        }
        listOf("ok", "yes but make it 7", "call Dad", "no, text her instead", "why?", "").forEach {
            assertNull(it, ActionCard.answerIn(it))
        }
    }
}
