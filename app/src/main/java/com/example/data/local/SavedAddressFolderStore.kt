package com.example.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

data class SavedAddressFolder(
    val id: String,
    val name: String,
    val colorHex: Long,
    val isBuiltIn: Boolean = false
)

/**
 * Persistent organization store for watch-only Saved Addresses in the Wallet tab.
 * Keeps built-in default folders (`Personal`, `Staking`, `Watchlist`) alongside user-created
 * folders and address-to-folder assignments without requiring destructive Room migrations.
 */
object SavedAddressFolderStore {
    private const val PREFS_NAME = "saved_address_folders_v1"
    private const val KEY_CUSTOM_FOLDERS_JSON = "custom_folders_json"
    private const val KEY_ASSIGNMENTS_JSON = "folder_assignments_json"

    const val FOLDER_ID_PERSONAL = "folder_personal"
    const val FOLDER_ID_STAKING = "folder_staking"
    const val FOLDER_ID_WATCHLIST = "folder_watchlist"

    val BUILT_IN_FOLDERS: List<SavedAddressFolder> = listOf(
        SavedAddressFolder(FOLDER_ID_PERSONAL, "Personal", 0xFF00E676, isBuiltIn = true),
        SavedAddressFolder(FOLDER_ID_STAKING, "Staking", 0xFFFFD54F, isBuiltIn = true),
        SavedAddressFolder(FOLDER_ID_WATCHLIST, "Watchlist", 0xFF00E5FF, isBuiltIn = true)
    )

    val CUSTOM_COLOR_PALETTE: List<Long> = listOf(
        0xFFD500F9,
        0xFFFF7043,
        0xFF29B6F6,
        0xFF66BB6A,
        0xFFFFCA28
    )

    fun loadFolders(context: Context): List<SavedAddressFolder> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_FOLDERS_JSON, null)
        val custom = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").trim()
                        val name = obj.optString("name").trim()
                        val color = obj.optLong("colorHex", CUSTOM_COLOR_PALETTE.first())
                        if (id.isNotEmpty() && name.isNotEmpty()) {
                            add(SavedAddressFolder(id = id, name = name, colorHex = color, isBuiltIn = false))
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
        return BUILT_IN_FOLDERS + custom
    }

    @Synchronized
    fun createFolder(context: Context, rawName: String, colorHex: Long? = null): SavedAddressFolder? {
        val cleanName = rawName.trim()
        if (cleanName.isEmpty()) return null
        val existing = loadFolders(context)
        if (existing.any { it.name.equals(cleanName, ignoreCase = true) }) {
            return existing.first { it.name.equals(cleanName, ignoreCase = true) }
        }
        val customOnly = existing.filterNot { it.isBuiltIn }
        val resolvedColor = colorHex ?: CUSTOM_COLOR_PALETTE[customOnly.size % CUSTOM_COLOR_PALETTE.size]
        val created = SavedAddressFolder(
            id = "folder_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            colorHex = resolvedColor,
            isBuiltIn = false
        )
        saveCustomFolders(context, customOnly + created)
        return created
    }

    @Synchronized
    fun renameFolder(context: Context, folderId: String, rawNewName: String): Boolean {
        val cleanName = rawNewName.trim()
        if (cleanName.isEmpty()) return false
        val customOnly = loadFolders(context).filterNot { it.isBuiltIn }
        if (customOnly.none { it.id == folderId }) return false
        val updated = customOnly.map { f ->
            if (f.id == folderId) f.copy(name = cleanName) else f
        }
        saveCustomFolders(context, updated)
        return true
    }

    @Synchronized
    fun deleteFolder(context: Context, folderId: String): Boolean {
        val customOnly = loadFolders(context).filterNot { it.isBuiltIn }
        val remaining = customOnly.filterNot { it.id == folderId }
        if (remaining.size == customOnly.size) return false
        saveCustomFolders(context, remaining)
        // Reassign any addresses pointing to the deleted folder back to default Watchlist
        val assignments = loadAssignments(context).toMutableMap()
        var modified = false
        assignments.entries.toList().forEach { (addr, assignedId) ->
            if (assignedId == folderId) {
                assignments.remove(addr)
                modified = true
            }
        }
        if (modified) {
            saveAssignments(context, assignments)
        }
        return true
    }

    fun loadAssignments(context: Context): Map<String, String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ASSIGNMENTS_JSON, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next()
                    val v = obj.optString(rawKey).trim()
                    val k = rawKey.trim().lowercase(Locale.US)
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        put(k, v)
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    fun assignAddressToFolder(context: Context, address: String, folderId: String?) {
        val key = address.trim().lowercase(Locale.US)
        if (key.isEmpty()) return
        val map = loadAssignments(context).toMutableMap()
        if (folderId.isNullOrBlank()) {
            map.remove(key)
        } else {
            map[key] = folderId.trim()
        }
        saveAssignments(context, map)
    }

    fun resolveFolderId(
        address: String,
        categoryFallback: String,
        assignments: Map<String, String>,
        validFolderIds: Set<String>
    ): String {
        val key = address.trim().lowercase(Locale.US)
        val explicit = assignments[key]
        if (!explicit.isNullOrBlank() && explicit in validFolderIds) {
            return explicit
        }
        val lowerCat = categoryFallback.lowercase(Locale.US)
        return when {
            "personal" in lowerCat || "self" in lowerCat || "retail" in lowerCat -> FOLDER_ID_PERSONAL
            "stak" in lowerCat || "pool" in lowerCat || "deleg" in lowerCat -> FOLDER_ID_STAKING
            else -> FOLDER_ID_WATCHLIST
        }
    }

    private fun saveCustomFolders(context: Context, customFolders: List<SavedAddressFolder>) {
        val arr = JSONArray()
        customFolders.forEach { f ->
            arr.put(
                JSONObject().apply {
                    put("id", f.id)
                    put("name", f.name)
                    put("colorHex", f.colorHex)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_FOLDERS_JSON, arr.toString())
            .apply()
    }

    private fun saveAssignments(context: Context, assignments: Map<String, String>) {
        val obj = JSONObject()
        assignments.forEach { (addr, folderId) -> obj.put(addr, folderId) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ASSIGNMENTS_JSON, obj.toString())
            .apply()
    }
}
