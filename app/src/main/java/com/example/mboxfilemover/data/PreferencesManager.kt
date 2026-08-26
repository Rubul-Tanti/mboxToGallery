package com.example.mboxfilemover.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "mbox_prefs")

/**
 * Persists the Mbox source tree Uri and the chosen destination tree Uri
 * across app restarts, using Jetpack DataStore Preferences (as required by
 * task requirement #24). The Uri strings themselves are meaningless without
 * a matching persisted permission grant from the system, which is checked
 * separately via SafManager.hasValidPermission().
 */
class PreferencesManager(private val context: Context) {

    private object Keys {
        val MBOX_TREE_URI = stringPreferencesKey("mbox_tree_uri")
        val DESTINATION_TREE_URI = stringPreferencesKey("destination_tree_uri")
    }

    val mboxTreeUri: Flow<String?> = context.dataStore.data.map { it[Keys.MBOX_TREE_URI] }
    val destinationTreeUri: Flow<String?> =
        context.dataStore.data.map { it[Keys.DESTINATION_TREE_URI] }

    suspend fun saveMboxTreeUri(uriString: String) {
        context.dataStore.edit { it[Keys.MBOX_TREE_URI] = uriString }
    }

    suspend fun saveDestinationTreeUri(uriString: String) {
        context.dataStore.edit { it[Keys.DESTINATION_TREE_URI] = uriString }
    }

    suspend fun clearMboxTreeUri() {
        context.dataStore.edit { it.remove(Keys.MBOX_TREE_URI) }
    }
}
