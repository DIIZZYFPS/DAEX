package com.daex.android.framework.desk

import com.google.gson.JsonElement

/**
 * The project open in the desktop's conversation (docs/portal.md "Projects"). A conversation
 * isn't tied to a folder: the agent opens one of the user's listed projects when asked, or on its
 * own, and any follower can switch it with `project.open`. A Portal from before projects sends
 * only `root`, and the phone shows that folder as before.
 */
class DeskProjects {

    data class Project(val name: String, val root: String)

    data class State(
        /** The open project's name; null when none is open. */
        val open: String? = null,
        val root: String? = null,
        /** What may be opened, by name. */
        val listed: List<Project> = emptyList(),
        /** The Portal knows projects (its hello said `project`); false for an older one. */
        val supported: Boolean = false
    ) {
        /** For the header: the project, else an older Portal's folder. */
        val label: String?
            get() = open ?: root?.trimEnd('/')?.substringAfterLast('/')?.takeIf { !supported && it.isNotEmpty() }
    }

    var state = State()
        private set

    fun hello(event: DeskEvent) {
        state = State(
            open = event.string("project"),
            root = event.string("root"),
            listed = listed(event.data.get("projects")),
            supported = event.data.has("project")
        )
    }

    /** The open project changed; the line to keep in the conversation, or null if it didn't. */
    fun changed(event: DeskEvent): String? {
        val was = state.open
        val now = event.string("project")
        state = state.copy(
            open = now,
            root = event.string("root"),
            listed = event.data.get("projects")?.let(::listed) ?: state.listed,
            supported = true
        )
        if (now == was) return null
        val who = when (val by = event.string("by").orEmpty()) {
            "", "agent" -> "icarus"
            "local" -> "the desktop"
            else -> by
        }
        return if (now != null) {
            "$who opened $now" + (was?.let { ", putting $it away" } ?: "")
        } else {
            "$who put ${was ?: "the project"} away. no project is open"
        }
    }

    private fun listed(element: JsonElement?): List<Project> =
        element?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { item ->
            val obj = item.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
            Project(name, obj.get("root")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty())
        }.orEmpty()
}
