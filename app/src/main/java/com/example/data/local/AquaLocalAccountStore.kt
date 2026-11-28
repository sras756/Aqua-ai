package com.example.data.local

import android.content.Context
import com.example.core.database.ChatMessageEntity
import com.example.core.database.ConversationEntity
import com.example.core.database.MemoryEntity
import com.example.core.database.MemoryTier
import com.example.data.model.AquaRoutine
import com.example.data.model.AquaSkill
import com.example.data.model.BrowsingTab
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.MemoryItem
import com.example.data.model.UserSettings
import com.example.data.model.WalletConfig
import com.example.data.repository.DriveHistorySnapshot
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID

/**
 * Local per-UID persistence store used when a user signs in with their own Aqua AI account
 * without linking Google Cloud Sync (Firebase.auth.currentUser == null).
 * Conversations and memories persist in encrypted SQLCipher Room tables; settings, skills,
 * wallets, browser tabs, and routines persist per-UID in private SharedPreferences.
 */
class AquaLocalAccountStore(context: Context) {
    private val appContext = context.applicationContext ?: context
    private val db = AquaCacheDatabase.getInstance(appContext)
    private val conversationDao = db.conversationDao()
    private val memoryDao = db.memoryDao()
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // --- SETTINGS ---

    fun observeSettings(uid: String): Flow<UserSettings> =
        revisionFlow.map { loadSettings(uid) }

    suspend fun saveSettings(uid: String, settings: UserSettings): Result<Unit> = runCatching {
        val obj = JSONObject().apply {
            put("userId", uid)
            put("preferredModel", settings.preferredModel.take(100))
            put("thinkingEnabled", settings.thinkingEnabled)
            put("fullInternetAccessEnabled", settings.fullInternetAccessEnabled)
            put("searchGroundingEnabled", settings.searchGroundingEnabled)
            put("mapsGroundingEnabled", settings.mapsGroundingEnabled)
            put("wakeWordEnabled", settings.wakeWordEnabled)
            put("backgroundAutomationEnabled", settings.backgroundAutomationEnabled)
            put("wakeWordPhrase", settings.wakeWordPhrase.ifBlank { "Hey Aqua" }.take(64))
            put("voiceLanguage", settings.voiceLanguage.ifBlank { "en-US" }.take(32))
            put("voiceSpeed", settings.voiceSpeed.coerceIn(0.25, 3.0))
            put("voicePitch", settings.voicePitch.coerceIn(0.25, 3.0))
            put("useGeminiTts", settings.useGeminiTts)
            put("autonomousReversibleActions", settings.autonomousReversibleActions)
            put("darkThemeMode", settings.darkThemeMode.ifBlank { "aqua_abyss" }.take(32))
            put("useCustomDirectApiKey", settings.useCustomDirectApiKey)
            put("aiWalletAccessEnabled", settings.aiWalletAccessEnabled)
            put("aiWalletTransferPrepareEnabled", settings.aiWalletTransferPrepareEnabled)
            put("ageYears", settings.ageYears.coerceIn(0, 120))
            put("ageGroup", settings.ageGroup.ifBlank { "unset" })
            put("gender", settings.gender.ifBlank { "unspecified" })
            put("ageGateConfirmed", settings.ageGateConfirmed)
        }
        prefs.edit().putString(key(uid, KEY_SETTINGS), obj.toString()).apply()
        bumpRevision()
    }

    private fun loadSettings(uid: String): UserSettings {
        val raw = prefs.getString(key(uid, KEY_SETTINGS), null) ?: return UserSettings(userId = uid)
        return runCatching {
            val obj = JSONObject(raw)
            UserSettings(
                userId = uid,
                preferredModel = obj.optString("preferredModel", UserSettings.MODEL_FLASH_38),
                thinkingEnabled = obj.optBoolean("thinkingEnabled", false),
                fullInternetAccessEnabled = obj.optBoolean("fullInternetAccessEnabled", true),
                searchGroundingEnabled = obj.optBoolean("searchGroundingEnabled", true),
                mapsGroundingEnabled = obj.optBoolean("mapsGroundingEnabled", false),
                wakeWordEnabled = obj.optBoolean("wakeWordEnabled", false),
                backgroundAutomationEnabled = obj.optBoolean("backgroundAutomationEnabled", false),
                wakeWordPhrase = obj.optString("wakeWordPhrase", "Hey Aqua"),
                voiceLanguage = obj.optString("voiceLanguage", "en-US"),
                voiceSpeed = obj.optDouble("voiceSpeed", 1.0),
                voicePitch = obj.optDouble("voicePitch", 1.0),
                useGeminiTts = obj.optBoolean("useGeminiTts", true),
                autonomousReversibleActions = obj.optBoolean("autonomousReversibleActions", true),
                darkThemeMode = obj.optString("darkThemeMode", "aqua_abyss"),
                useCustomDirectApiKey = obj.optBoolean("useCustomDirectApiKey", false),
                aiWalletAccessEnabled = obj.optBoolean("aiWalletAccessEnabled", true),
                aiWalletTransferPrepareEnabled = obj.optBoolean("aiWalletTransferPrepareEnabled", true),
                ageYears = obj.optInt("ageYears", 0),
                ageGroup = obj.optString("ageGroup", "unset"),
                gender = obj.optString("gender", "unspecified"),
                ageGateConfirmed = obj.optBoolean("ageGateConfirmed", false)
            )
        }.getOrDefault(UserSettings(userId = uid))
    }

    // --- CONVERSATIONS & MESSAGES ---

    fun observeConversations(uid: String): Flow<List<Conversation>> =
        conversationDao.observeConversations(uid).map { entities ->
            entities.map { it.toModel() }
        }

    suspend fun createConversation(
        uid: String,
        title: String,
        modelUsed: String,
        customId: String? = null
    ): Result<String> = runCatching {
        val id = customId?.trim()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val existing = conversationDao.getById(id)
        if (existing != null) {
            conversationDao.upsertConversation(
                existing.copy(
                    title = title.ifBlank { existing.title }.take(120),
                    modelUsed = modelUsed.ifBlank { existing.modelUsed }.take(100),
                    updatedAtMs = now
                )
            )
        } else {
            conversationDao.upsertConversation(
                ConversationEntity(
                    id = id,
                    userId = uid,
                    title = title.ifBlank { "New Conversation" }.take(120),
                    modelUsed = modelUsed.ifBlank { UserSettings.MODEL_FLASH_38 }.take(100),
                    messageCount = 0L,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            )
        }
        id
    }

    suspend fun updateConversationMeta(
        conversationId: String,
        title: String? = null,
        summary: String? = null,
        modelUsed: String? = null,
        incrementMessageCountBy: Long = 0L
    ): Result<Unit> = runCatching {
        val existing = conversationDao.getById(conversationId) ?: return@runCatching
        conversationDao.upsertConversation(
            existing.copy(
                title = title?.ifBlank { "Conversation" }?.take(120) ?: existing.title,
                summary = summary?.take(500) ?: existing.summary,
                modelUsed = modelUsed?.ifBlank { UserSettings.MODEL_FLASH_38 }?.take(100) ?: existing.modelUsed,
                messageCount = (existing.messageCount + incrementMessageCountBy).coerceAtLeast(0L),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> = runCatching {
        conversationDao.deleteMessagesForConversation(conversationId)
        conversationDao.deleteConversation(conversationId)
    }

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        conversationDao.observeMessages(conversationId).map { entities ->
            entities.map { it.toModel() }
        }

    suspend fun addMessage(uid: String, message: ChatMessage): Result<String> = runCatching {
        val id = message.id.trim().takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        conversationDao.upsertMessage(
            ChatMessageEntity(
                id = id,
                conversationId = message.conversationId,
                userId = uid,
                role = message.role.lowercase().ifBlank { "user" },
                content = message.content.take(32000),
                modelUsed = message.modelUsed.take(100),
                attachmentName = message.attachmentName.take(255),
                attachmentMime = message.attachmentMime.take(128),
                toolActionsJson = message.toolActionsJson.take(16000),
                groundingSourcesJson = message.groundingSourcesJson.take(16000),
                createdAtMs = message.createdAt?.toDate()?.time ?: now,
                updatedAtMs = now
            )
        )
        id
    }

    suspend fun fetchAllConversationsWithMessagesOnce(uid: String): Result<List<Pair<Conversation, List<ChatMessage>>>> =
        runCatching {
            val convs = conversationDao.getConversations(uid).map { it.toModel() }
            convs.map { conv ->
                val msgs = conversationDao.getMessages(conv.id).map { it.toModel() }
                conv to msgs
            }
        }

    // --- MEMORIES ---

    fun observeMemories(uid: String): Flow<List<MemoryItem>> =
        memoryDao.observeMemories(uid).map { entities ->
            entities.map { it.toModel() }
        }

    suspend fun saveMemory(uid: String, memory: MemoryItem): Result<String> = runCatching {
        val id = memory.id.trim().takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        memoryDao.upsertMemory(
            MemoryEntity(
                id = id,
                userId = uid,
                tier = MemoryTier.LONG_TERM,
                category = memory.category.lowercase().ifBlank { "fact" },
                title = memory.title.ifBlank { "Memory" }.take(120),
                content = memory.content.ifBlank { "-" }.take(4000),
                approvedByUser = memory.approvedByUser,
                createdAtMs = memory.createdAt?.toDate()?.time ?: now,
                updatedAtMs = now
            )
        )
        id
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> = runCatching {
        memoryDao.hardDeleteMemory(memoryId)
    }

    suspend fun fetchMemoriesOnce(uid: String): Result<List<MemoryItem>> = runCatching {
        memoryDao.getMemories(uid).map { it.toModel() }
    }

    suspend fun importDriveSnapshot(uid: String, snapshot: DriveHistorySnapshot): Result<Pair<Int, Int>> =
        runCatching {
            var restoredConvs = 0
            var restoredMems = 0
            snapshot.conversations.forEach { conv ->
                if (conversationDao.getById(conv.id) == null) {
                    val convId = createConversation(uid, conv.title, conv.modelUsed, conv.id.ifBlank { null }).getOrThrow()
                    conv.messages.forEach { msg ->
                        addMessage(
                            uid,
                            ChatMessage(
                                id = msg.id,
                                conversationId = convId,
                                userId = uid,
                                role = msg.role,
                                content = msg.content,
                                modelUsed = msg.modelUsed,
                                attachmentName = msg.attachmentName,
                                attachmentMime = msg.attachmentMime,
                                toolActionsJson = msg.toolActionsJson,
                                groundingSourcesJson = msg.groundingSourcesJson
                            )
                        )
                    }
                    restoredConvs++
                }
            }
            snapshot.memories.forEach { mem ->
                saveMemory(
                    uid,
                    MemoryItem(
                        id = mem.id,
                        userId = uid,
                        category = mem.category,
                        title = mem.title,
                        content = mem.content,
                        approvedByUser = true
                    )
                )
                restoredMems++
            }
            restoredConvs to restoredMems
        }

    // --- SKILLS ---

    fun observeSkills(uid: String): Flow<List<AquaSkill>> =
        revisionFlow.map { loadSkills(uid).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L } }

    suspend fun saveSkill(uid: String, skill: AquaSkill): Result<String> = runCatching {
        val id = skill.id.trim().takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = Timestamp.now()
        val list = loadSkills(uid).toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        val normalized = skill.copy(
            id = id,
            userId = uid,
            createdAt = if (idx >= 0) list[idx].createdAt ?: now else now,
            updatedAt = now
        )
        if (idx >= 0) list[idx] = normalized else list.add(0, normalized)
        persistSkills(uid, list)
        id
    }

    suspend fun toggleSkillEnabled(uid: String, skillId: String, enabled: Boolean): Result<Unit> = runCatching {
        val list = loadSkills(uid).map {
            if (it.id == skillId) it.copy(enabled = enabled, updatedAt = Timestamp.now()) else it
        }
        persistSkills(uid, list)
    }

    suspend fun deleteSkill(uid: String, skillId: String): Result<Unit> = runCatching {
        persistSkills(uid, loadSkills(uid).filterNot { it.id == skillId })
    }

    // --- WALLET CONFIGS ---

    fun observeWalletConfigs(uid: String): Flow<List<WalletConfig>> =
        revisionFlow.map { loadWallets(uid).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L } }

    suspend fun saveWalletConfig(uid: String, config: WalletConfig): Result<String> = runCatching {
        val id = config.id.trim().takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = Timestamp.now()
        val list = loadWallets(uid).toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        val normalized = config.copy(
            id = id,
            userId = uid,
            createdAt = if (idx >= 0) list[idx].createdAt ?: now else now,
            updatedAt = now
        )
        if (idx >= 0) list[idx] = normalized else list.add(0, normalized)
        persistWallets(uid, list)
        id
    }

    suspend fun deleteWalletConfig(uid: String, walletId: String): Result<Unit> = runCatching {
        persistWallets(uid, loadWallets(uid).filterNot { it.id == walletId })
    }

    // --- BROWSER TABS ---

    fun observeBrowserTabs(uid: String): Flow<List<BrowsingTab>> =
        revisionFlow.map { loadBrowserTabs(uid).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L } }

    suspend fun saveBrowserTab(uid: String, tab: BrowsingTab): Result<String> = runCatching {
        val id = tab.id.trim().takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = Timestamp.now()
        val list = loadBrowserTabs(uid).toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        val normalized = tab.copy(
            id = id,
            userId = uid,
            createdAt = if (idx >= 0) list[idx].createdAt ?: now else now,
            updatedAt = now
        )
        if (idx >= 0) list[idx] = normalized else list.add(0, normalized)
        persistBrowserTabs(uid, list)
        id
    }

    suspend fun deleteBrowserTab(uid: String, tabId: String): Result<Unit> = runCatching {
        persistBrowserTabs(uid, loadBrowserTabs(uid).filterNot { it.id == tabId })
    }

    // --- ROUTINES ---

    fun observeRoutines(uid: String): Flow<List<AquaRoutine>> =
        revisionFlow.map { loadRoutines(uid).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L } }

    suspend fun saveRoutine(uid: String, routine: AquaRoutine): Result<String> = runCatching {
        val id = routine.id.trim().takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = Timestamp.now()
        val list = loadRoutines(uid).toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        val normalized = routine.copy(
            id = id,
            userId = uid,
            createdAt = if (idx >= 0) list[idx].createdAt ?: now else now,
            updatedAt = now
        )
        if (idx >= 0) list[idx] = normalized else list.add(0, normalized)
        persistRoutines(uid, list)
        id
    }

    suspend fun recordRoutineRun(uid: String, routineId: String, summary: String): Result<Unit> = runCatching {
        val list = loadRoutines(uid).map {
            if (it.id == routineId) {
                it.copy(
                    runCount = it.runCount + 1L,
                    lastRunSummary = summary.take(1000),
                    updatedAt = Timestamp.now()
                )
            } else {
                it
            }
        }
        persistRoutines(uid, list)
    }

    suspend fun deleteRoutine(uid: String, routineId: String): Result<Unit> = runCatching {
        persistRoutines(uid, loadRoutines(uid).filterNot { it.id == routineId })
    }

    // --- JSON SERIALIZATION HELPERS ---

    private fun loadSkills(uid: String): List<AquaSkill> {
        val raw = prefs.getString(key(uid, KEY_SKILLS), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AquaSkill(
                            id = o.optString("id"),
                            userId = uid,
                            name = o.optString("name"),
                            description = o.optString("description"),
                            version = o.optString("version", "1.0.0"),
                            format = o.optString("format", "custom"),
                            instructions = o.optString("instructions"),
                            requiredPermissions = o.optJSONArray("requiredPermissions").toStringList(),
                            tools = o.optJSONArray("tools").toStringList(),
                            configJson = o.optString("configJson", "{}"),
                            securityStatus = o.optString("securityStatus", "verified"),
                            securityReport = o.optString("securityReport"),
                            enabled = o.optBoolean("enabled", true),
                            sourceLabel = o.optString("sourceLabel", "user-created"),
                            createdAt = o.optLong("createdAtMs", 0L).toTimestampOrNull(),
                            updatedAt = o.optLong("updatedAtMs", 0L).toTimestampOrNull()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSkills(uid: String, list: List<AquaSkill>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("description", s.description)
                put("version", s.version)
                put("format", s.format)
                put("instructions", s.instructions)
                put("requiredPermissions", JSONArray(s.requiredPermissions))
                put("tools", JSONArray(s.tools))
                put("configJson", s.configJson)
                put("securityStatus", s.securityStatus)
                put("securityReport", s.securityReport)
                put("enabled", s.enabled)
                put("sourceLabel", s.sourceLabel)
                put("createdAtMs", s.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                put("updatedAtMs", s.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            })
        }
        prefs.edit().putString(key(uid, KEY_SKILLS), arr.toString()).apply()
        bumpRevision()
    }

    private fun loadWallets(uid: String): List<WalletConfig> {
        val raw = prefs.getString(key(uid, KEY_WALLETS), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        WalletConfig(
                            id = o.optString("id"),
                            userId = uid,
                            walletProductName = o.optString("walletProductName"),
                            developerName = o.optString("developerName"),
                            packageName = o.optString("packageName"),
                            integrationMethod = o.optString("integrationMethod", "unverified"),
                            networkName = o.optString("networkName", "Ethereum Mainnet"),
                            rpcEndpoint = o.optString("rpcEndpoint"),
                            publicAddress = o.optString("publicAddress"),
                            connectionStatus = o.optString("connectionStatus", "disconnected"),
                            docsUrl = o.optString("docsUrl"),
                            createdAt = o.optLong("createdAtMs", 0L).toTimestampOrNull(),
                            updatedAt = o.optLong("updatedAtMs", 0L).toTimestampOrNull()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistWallets(uid: String, list: List<WalletConfig>) {
        val arr = JSONArray()
        list.forEach { w ->
            arr.put(JSONObject().apply {
                put("id", w.id)
                put("walletProductName", w.walletProductName)
                put("developerName", w.developerName)
                put("packageName", w.packageName)
                put("integrationMethod", w.integrationMethod)
                put("networkName", w.networkName)
                put("rpcEndpoint", w.rpcEndpoint)
                put("publicAddress", w.publicAddress)
                put("connectionStatus", w.connectionStatus)
                put("docsUrl", w.docsUrl)
                put("createdAtMs", w.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                put("updatedAtMs", w.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            })
        }
        prefs.edit().putString(key(uid, KEY_WALLETS), arr.toString()).apply()
        bumpRevision()
    }

    private fun loadBrowserTabs(uid: String): List<BrowsingTab> {
        val raw = prefs.getString(key(uid, KEY_TABS), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        BrowsingTab(
                            id = o.optString("id"),
                            userId = uid,
                            title = o.optString("title"),
                            url = o.optString("url"),
                            lastSummary = o.optString("lastSummary"),
                            isActive = o.optBoolean("isActive", true),
                            createdAt = o.optLong("createdAtMs", 0L).toTimestampOrNull(),
                            updatedAt = o.optLong("updatedAtMs", 0L).toTimestampOrNull()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistBrowserTabs(uid: String, list: List<BrowsingTab>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("url", t.url)
                put("lastSummary", t.lastSummary)
                put("isActive", t.isActive)
                put("createdAtMs", t.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                put("updatedAtMs", t.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            })
        }
        prefs.edit().putString(key(uid, KEY_TABS), arr.toString()).apply()
        bumpRevision()
    }

    private fun loadRoutines(uid: String): List<AquaRoutine> {
        val raw = prefs.getString(key(uid, KEY_ROUTINES), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AquaRoutine(
                            id = o.optString("id"),
                            userId = uid,
                            title = o.optString("title"),
                            prompt = o.optString("prompt"),
                            category = o.optString("category", "productivity"),
                            speakResult = o.optBoolean("speakResult", false),
                            runCount = o.optLong("runCount", 0L),
                            lastRunSummary = o.optString("lastRunSummary"),
                            createdAt = o.optLong("createdAtMs", 0L).toTimestampOrNull(),
                            updatedAt = o.optLong("updatedAtMs", 0L).toTimestampOrNull()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistRoutines(uid: String, list: List<AquaRoutine>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("prompt", r.prompt)
                put("category", r.category)
                put("speakResult", r.speakResult)
                put("runCount", r.runCount)
                put("lastRunSummary", r.lastRunSummary)
                put("createdAtMs", r.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                put("updatedAtMs", r.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            })
        }
        prefs.edit().putString(key(uid, KEY_ROUTINES), arr.toString()).apply()
        bumpRevision()
    }

    private fun ConversationEntity.toModel(): Conversation = Conversation(
        id = id,
        userId = userId,
        title = title,
        summary = summary,
        modelUsed = modelUsed,
        messageCount = messageCount,
        createdAt = Timestamp(Date(createdAtMs)),
        updatedAt = Timestamp(Date(updatedAtMs))
    )

    private fun ChatMessageEntity.toModel(): ChatMessage = ChatMessage(
        id = id,
        userId = userId,
        conversationId = conversationId,
        role = role,
        content = content,
        modelUsed = modelUsed,
        attachmentName = attachmentName,
        attachmentMime = attachmentMime,
        toolActionsJson = toolActionsJson,
        groundingSourcesJson = groundingSourcesJson,
        createdAt = Timestamp(Date(createdAtMs)),
        updatedAt = Timestamp(Date(updatedAtMs))
    )

    private fun MemoryEntity.toModel(): MemoryItem = MemoryItem(
        id = id,
        userId = userId,
        category = category,
        title = title,
        content = content,
        approvedByUser = approvedByUser,
        createdAt = Timestamp(Date(createdAtMs)),
        updatedAt = Timestamp(Date(updatedAtMs))
    )

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val item = optString(i, "").trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    private fun Long.toTimestampOrNull(): Timestamp? =
        if (this > 0L) Timestamp(Date(this)) else null

    private fun key(uid: String, suffix: String): String = "${uid.ifBlank { "default" }}_$suffix"

    private fun bumpRevision() {
        revisionFlow.update { it + 1L }
    }

    companion object {
        private const val PREFS_NAME = "aqua_local_account_store_prefs"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_SKILLS = "skills_json"
        private const val KEY_WALLETS = "wallets_json"
        private const val KEY_TABS = "tabs_json"
        private const val KEY_ROUTINES = "routines_json"

        private val revisionFlow = MutableStateFlow(0L)
    }
}
