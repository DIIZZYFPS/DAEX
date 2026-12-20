package com.daex.android.framework.tools

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone

/** Turns "mom" into a number or address. */
class Contacts(private val context: Context, private val permissions: RuntimePermissions) {

    /** `type` is what the address book calls the number: "mobile", "work". */
    data class Entry(val name: String, val address: String, val type: String = "")

    /** Who it could be, or what to ask the user instead. */
    sealed interface Found {
        /** One person's numbers, the best first; or several people, for the user to pick from. */
        data class People(val entries: List<Entry>) : Found {
            val isOnePerson: Boolean get() = entries.distinctBy { it.name.lowercase() }.size == 1
        }
        data class Problem(val text: String) : Found
    }

    suspend fun phone(who: String): Found =
        if (isPhoneNumber(who)) {
            Found.People(listOf(Entry(who, who)))
        } else {
            find(who, Phone.CONTENT_FILTER_URI, "phone number")
        }

    suspend fun email(who: String): Found =
        if ('@' in who) Found.People(listOf(Entry(who, who))) else find(who, Email.CONTENT_FILTER_URI, "email address")

    private suspend fun find(who: String, table: Uri, what: String): Found {
        if (!permissions.has(Manifest.permission.READ_CONTACTS)) {
            return Found.Problem("I can't look up $who without access to your contacts. What's their $what?")
        }
        val entries = mutableListOf<Entry>()
        // These columns have the same names in both tables.
        context.contentResolver.query(
            Uri.withAppendedPath(table, Uri.encode(who)),
            arrayOf(Phone.DISPLAY_NAME, Phone.DATA, Phone.TYPE, Phone.LABEL),
            null,
            null,
            "${Phone.IS_SUPER_PRIMARY} DESC, ${Phone.IS_PRIMARY} DESC"
        )?.use { rows ->
            while (rows.moveToNext()) {
                val address = rows.getString(1) ?: continue
                val type = if (table == Phone.CONTENT_FILTER_URI) {
                    Phone.getTypeLabel(context.resources, rows.getInt(2), rows.getString(LABEL_COLUMN))
                } else {
                    Email.getTypeLabel(context.resources, rows.getInt(2), rows.getString(LABEL_COLUMN))
                }
                entries += Entry(rows.getString(0) ?: who, address, type.toString().lowercase())
            }
        }
        return pick(who, entries, what)
    }

    companion object {
        private const val SHOWN = 5
        private const val MIN_DIGITS = 3
        private const val LABEL_COLUMN = 3

        /** Not a person: the user themselves, or a blank the model left to fill in. */
        fun isNobody(who: String): Boolean =
            who.lowercase().removePrefix("the ") in setOf("user", "me", "myself", "you") || who.startsWith("[")

        fun isPhoneNumber(text: String): Boolean =
            text.all { it.isDigit() || it in "+-(). #*" } && text.count { it.isDigit() } >= MIN_DIGITS

        /** An exact name wins over longer ones; with several people, each is listed once. */
        fun pick(who: String, entries: List<Entry>, what: String): Found {
            val exact = entries.filter { it.name.equals(who, ignoreCase = true) }
            val matches = exact.ifEmpty { entries }
            val people = matches.distinctBy { it.name.lowercase() }
            return when (people.size) {
                0 -> Found.Problem("I didn't find $who with a $what in your contacts. What is it?")
                1 -> Found.People(matches.distinctBy { entry -> entry.address.filterNot { it in " -()." } }.take(SHOWN))
                else -> Found.People(people.take(SHOWN))
            }
        }
    }
}
