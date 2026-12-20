package com.daex.android.framework.tools

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone

/** Turns "mom" into a number or address. */
class Contacts(private val context: Context, private val permissions: RuntimePermissions) {

    data class Entry(val name: String, val address: String)

    /** One match, or what to ask the user instead. */
    sealed interface Found {
        data class One(val entry: Entry) : Found
        data class Problem(val text: String) : Found
    }

    suspend fun phone(who: String): Found =
        if (isPhoneNumber(who)) Found.One(Entry(who, who)) else find(who, Phone.CONTENT_FILTER_URI, "phone number")

    suspend fun email(who: String): Found =
        if ('@' in who) Found.One(Entry(who, who)) else find(who, Email.CONTENT_FILTER_URI, "email address")

    private suspend fun find(who: String, table: Uri, what: String): Found {
        if (!permissions.has(Manifest.permission.READ_CONTACTS)) {
            return Found.Problem("I can't look up $who without access to your contacts. What's their $what?")
        }
        val entries = mutableListOf<Entry>()
        // DISPLAY_NAME and DATA have the same column names in both tables.
        context.contentResolver.query(
            Uri.withAppendedPath(table, Uri.encode(who)),
            arrayOf(Phone.DISPLAY_NAME, Phone.DATA),
            null,
            null,
            null
        )?.use { rows ->
            while (rows.moveToNext()) {
                val address = rows.getString(1) ?: continue
                entries += Entry(rows.getString(0) ?: who, address)
            }
        }
        return pick(who, entries, what)
    }

    companion object {
        private const val SHOWN = 5
        private const val MIN_DIGITS = 3

        /** Not a person: the user themselves, or a blank the model left to fill in. */
        fun isNobody(who: String): Boolean =
            who.lowercase().removePrefix("the ") in setOf("user", "me", "myself", "you") || who.startsWith("[")

        fun isPhoneNumber(text: String): Boolean =
            text.all { it.isDigit() || it in "+-(). #*" } && text.count { it.isDigit() } >= MIN_DIGITS

        /** An exact name wins over longer ones; one person's first number wins over their others. */
        fun pick(who: String, entries: List<Entry>, what: String): Found {
            val exact = entries.filter { it.name.equals(who, ignoreCase = true) }
            val people = exact.ifEmpty { entries }.distinctBy { it.name.lowercase() }
            return when (people.size) {
                0 -> Found.Problem("I didn't find $who with a $what in your contacts. What is it?")
                1 -> Found.One(people.single())
                else -> Found.Problem(
                    "I found more than one $who: ${people.take(SHOWN).joinToString { it.name }}. Which one?"
                )
            }
        }
    }
}
