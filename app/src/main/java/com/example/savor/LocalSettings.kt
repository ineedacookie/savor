package com.example.savor

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class GeminiModel(val apiId: String, val label: String) {
    FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"),
    FLASH_36("gemini-3.6-flash", "Gemini 3.6 Flash"),
    FLASH_38("gemini-3.8-flash", "Gemini 3.8 Flash")
}

class LocalSettings(context: Context) {
    private val prefs = context.getSharedPreferences("savor_settings", Context.MODE_PRIVATE)
    private val keyAlias = "savor_gemini_key"
    internal var familyMembers: List<FamilyMember>
        get() = runCatching {
            val saved = decrypt(prefs.getString("family_members", null))
            if (saved.isBlank()) emptyList() else JSONArray(saved).objects()
                .mapNotNull { runCatching { FamilyMember.fromJson(it) }.getOrNull() }
        }.getOrDefault(emptyList())
        set(value) {
            prefs.edit().putString("family_members", encrypt(JSONArray(value.map(FamilyMember::toJson)).toString())).apply()
        }
    var stylePrompt: String
        get() = prefs.getString("style", DEFAULT_STYLE) ?: DEFAULT_STYLE
        set(value) { prefs.edit().putString("style", value).apply() }
    var geminiKey: String
        get() = decrypt(prefs.getString("api_key", null))
        set(value) { prefs.edit().putString("api_key", encrypt(value)).apply() }
    val hasGeminiKey: Boolean get() = geminiKey.isNotBlank()
    var geminiModel: GeminiModel
        get() = GeminiModel.entries.firstOrNull { it.apiId == prefs.getString("gemini_model", null) }
            ?: GeminiModel.FLASH_LITE
        set(value) { prefs.edit().putString("gemini_model", value.apiId).apply() }
    var weekJson: String?
        get() = prefs.getString("week", null)
        set(value) { prefs.edit().putString("week", value).apply() }
    var shoppingListJson: String?
        get() = prefs.getString("shopping_list", null)
        set(value) { prefs.edit().putString("shopping_list", value).apply() }
    var useRecentChatContext: Boolean
        get() = prefs.getBoolean("recent_chat_context", true)
        set(value) { prefs.edit().putBoolean("recent_chat_context", value).apply() }
    var servings: Int
        get() = prefs.getInt("servings", 2)
        set(value) { prefs.edit().putInt("servings", value.coerceIn(1, 12)).apply() }
    var useSharedTextForPlanning: Boolean
        get() = prefs.getBoolean("share_to_plan", true)
        set(value) { prefs.edit().putBoolean("share_to_plan", value).apply() }
    var visibleMealTypes: Set<String>
        get() {
            val raw = prefs.getString("visible_meal_types", null) ?: return allMealTypes.toSet()
            val parsed = raw.split(',').map(String::trim).filter { it in allMealTypes }.toSet()
            return parsed.ifEmpty { allMealTypes.toSet() }
        }
        set(value) {
            val normalized = allMealTypes.filter { it in value }.ifEmpty { allMealTypes }
            prefs.edit().putString("visible_meal_types", normalized.joinToString(",")).apply()
        }
    var planWeekOverview: Boolean
        get() = prefs.getBoolean("plan_week_overview", false)
        set(value) { prefs.edit().putBoolean("plan_week_overview", value).apply() }
    var showPlanMacrosOnCards: Boolean
        get() = prefs.getBoolean("plan_card_macros", true)
        set(value) { prefs.edit().putBoolean("plan_card_macros", value).apply() }
    var showPlanDailyTargets: Boolean
        get() = prefs.getBoolean("plan_daily_targets", true)
        set(value) { prefs.edit().putBoolean("plan_daily_targets", value).apply() }
    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private fun encrypt(value: String): String {
        if (value.isBlank()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(value: String?): String = try {
        if (value.isNullOrBlank()) "" else {
            val bytes = Base64.decode(value, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
                doFinal(bytes.copyOfRange(12, bytes.size)).decodeToString()
            }
        }
    } catch (_: Exception) { "" }

    companion object {
        const val DEFAULT_STYLE = "Plan Mediterranean meals with no fish or mushrooms. Favor vegetables, beans, whole grains, olive oil, and herbs. Keep prep practical and reuse ingredients across the week. Include breakfast, lunch, dinner, and one snack each day. Avoid repeating the same main dish."
    }
}
