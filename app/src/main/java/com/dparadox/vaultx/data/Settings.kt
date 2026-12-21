package com.dparadox.vaultx.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.dparadox.vaultx.security.Crypto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vxStore by preferencesDataStore("vaultx_settings")

class Settings(private val ctx: Context) {
    private object K {
        val trashDays = intPreferencesKey("trash_days")
        val theme = stringPreferencesKey("theme")
        val liquidGlass = booleanPreferencesKey("liquid_glass")
        val uiStyle = stringPreferencesKey("ui_style")
        val privMode = stringPreferencesKey("priv_mode")
        val lock = booleanPreferencesKey("app_lock")
        val cfPath = stringPreferencesKey("cf_path")
        val shortcuts = stringSetPreferencesKey("custom_shortcuts")
        val terms = booleanPreferencesKey("terms_accepted")
        val tunnelProto = stringPreferencesKey("tunnel_protocol")
        val updAuto = booleanPreferencesKey("update_auto_check")
        val updLast = longPreferencesKey("update_last_check")
        val updDismissed = stringPreferencesKey("update_dismissed_tag")
        val cfDomain = stringPreferencesKey("cf_domain")
        val cfTunnelToken = stringPreferencesKey("cf_tunnel_token")
        val cfApiToken = stringPreferencesKey("cf_api_token")
        val ftpPort = intPreferencesKey("ftp_port")
        val ftpUser = stringPreferencesKey("ftp_user")
        val ftpPass = stringPreferencesKey("ftp_pass")
        val ftpRandom = booleanPreferencesKey("ftp_random")
        val ftpHidden = booleanPreferencesKey("ftp_hidden")
        val ftpReadOnly = booleanPreferencesKey("ftp_readonly")
        val gdClientId = stringPreferencesKey("gd_client_id")
        val gdSecret = stringPreferencesKey("gd_client_secret")
        val gdRefresh = stringPreferencesKey("gd_refresh")
        val gdAccess = stringPreferencesKey("gd_access")
        val gdExpiry = longPreferencesKey("gd_expiry")
        val gdEmail = stringPreferencesKey("gd_email")
        val gdAccounts = stringPreferencesKey("gd_accounts")
        val gdActive = stringPreferencesKey("gd_active")
    }

    private fun <T> f(k: Preferences.Key<T>, d: T): Flow<T> = ctx.vxStore.data.map { it[k] ?: d }
    private suspend fun <T> p(k: Preferences.Key<T>, v: T) { ctx.vxStore.edit { it[k] = v } }

    val trashDays = f(K.trashDays, 30);                 suspend fun setTrashDays(v: Int) = p(K.trashDays, v)
    val theme = f(K.theme, "system");                   suspend fun setTheme(v: String) = p(K.theme, v)
    val liquidGlass = f(K.liquidGlass, true);           suspend fun setLiquidGlass(v: Boolean) = p(K.liquidGlass, v)
    /** Whole-app UI style key ("main", "purple_dark", ...). */
    val uiStyle = f(K.uiStyle, "main");                suspend fun setUiStyle(v: String) = p(K.uiStyle, v)
    /** System file access for Android/data & Android/obb: "off", "root" or "shizuku". */
    val privMode = f(K.privMode, "off");                suspend fun setPrivMode(v: String) = p(K.privMode, v)
    val appLock = f(K.lock, false);                     suspend fun setAppLock(v: Boolean) = p(K.lock, v)
    /** Custom Files shortcuts, each encoded as "createdAt|type|value|label" (type = dir or ext). */
    val shortcuts = f(K.shortcuts, emptySet<String>());   suspend fun setShortcuts(v: Set<String>) = p(K.shortcuts, v)
    val cfPath = f(K.cfPath, "");                       suspend fun setCfPath(v: String) = p(K.cfPath, v.trim())
    /** Privacy policy + terms accepted on first launch. */
    val termsAccepted = f(K.terms, false);              suspend fun setTermsAccepted(v: Boolean) = p(K.terms, v)
    // ---- app updates (GitHub releases) ----
    val updateAuto = f(K.updAuto, true);                suspend fun setUpdateAuto(v: Boolean) = p(K.updAuto, v)
    val updateLastCheck = f(K.updLast, 0L);             suspend fun setUpdateLastCheck(v: Long) = p(K.updLast, v)
    /** Newest version the user chose "Later" for; the automatic check does not ask again until a newer one appears. */
    val updateDismissed = f(K.updDismissed, "");        suspend fun setUpdateDismissed(v: String) = p(K.updDismissed, v)

    // ---- your own domain on Cloudflare (named tunnel); tokens are stored encrypted ----
    val cfDomain = f(K.cfDomain, "");                   suspend fun setCfDomain(v: String) = p(K.cfDomain, v.trim().lowercase())
    val cfTunnelToken: Flow<String> = ctx.vxStore.data.map { pr ->
        pr[K.cfTunnelToken]?.let { runCatching { Crypto.decryptString(it) }.getOrDefault("") } ?: ""
    }
    suspend fun setCfTunnelToken(v: String) = p(K.cfTunnelToken, if (v.isBlank()) "" else Crypto.encryptString(v.trim()))
    val cfApiToken: Flow<String> = ctx.vxStore.data.map { pr ->
        pr[K.cfApiToken]?.let { runCatching { Crypto.decryptString(it) }.getOrDefault("") } ?: ""
    }
    suspend fun setCfApiToken(v: String) = p(K.cfApiToken, if (v.isBlank()) "" else Crypto.encryptString(v.trim()))

    /** cloudflared transport: "http2" (default), "quic" (often faster on mobile networks) or "auto". */
    val tunnelProtocol = f(K.tunnelProto, "http2");     suspend fun setTunnelProtocol(v: String) = p(K.tunnelProto, v)

    // ---- FTP server ----
    val ftpPort = f(K.ftpPort, 2121);                   suspend fun setFtpPort(v: Int) = p(K.ftpPort, v)
    val ftpUser = f(K.ftpUser, "vaultx");               suspend fun setFtpUser(v: String) = p(K.ftpUser, v.trim().ifBlank { "vaultx" })
    /** FTP password is stored encrypted with a Keystore key (plain values from older versions still read). */
    val ftpPass: Flow<String> = ctx.vxStore.data.map { pr ->
        pr[K.ftpPass]?.let { runCatching { Crypto.decryptString(it) }.getOrDefault(it) } ?: ""
    }
    suspend fun setFtpPass(v: String) = p(K.ftpPass, if (v.isEmpty()) "" else Crypto.encryptString(v))
    val ftpRandom = f(K.ftpRandom, false);              suspend fun setFtpRandom(v: Boolean) = p(K.ftpRandom, v)
    val ftpHidden = f(K.ftpHidden, false);              suspend fun setFtpHidden(v: Boolean) = p(K.ftpHidden, v)
    val ftpReadOnly = f(K.ftpReadOnly, false);          suspend fun setFtpReadOnly(v: Boolean) = p(K.ftpReadOnly, v)

    // ---- Google Drive (your own OAuth "Desktop app" client; secret and tokens are encrypted) ----
    val gdClientId = f(K.gdClientId, "");               suspend fun setGdClientId(v: String) = p(K.gdClientId, v.trim())
    val gdSecret: Flow<String> = ctx.vxStore.data.map { pr ->
        pr[K.gdSecret]?.let { runCatching { Crypto.decryptString(it) }.getOrDefault("") } ?: ""
    }
    suspend fun setGdSecret(v: String) = p(K.gdSecret, if (v.isBlank()) "" else Crypto.encryptString(v.trim()))
    /** Signed-in Google accounts (several allowed). Stored encrypted as one JSON text. */
    val gdAccounts: Flow<List<GdAccount>> = ctx.vxStore.data.map { pr ->
        val raw = pr[K.gdAccounts]
        if (raw != null) {
            parseAccounts(runCatching { Crypto.decryptString(raw) }.getOrDefault("[]"))
        } else {
            // sign-in made with v0.1.4 - v0.1.6 (single account)
            val old = pr[K.gdRefresh]?.let { runCatching { Crypto.decryptString(it) }.getOrDefault("") }.orEmpty()
            if (old.isEmpty()) emptyList() else listOf(
                GdAccount(
                    pr[K.gdEmail].orEmpty().ifBlank { "Google account" }, old,
                    pr[K.gdAccess]?.let { runCatching { Crypto.decryptString(it) }.getOrDefault("") }.orEmpty(), pr[K.gdExpiry] ?: 0L
                )
            )
        }
    }
    /** Email of the account that is used right now ("" = the first one). */
    val gdActive = f(K.gdActive, "");                   suspend fun setGdActive(v: String) = p(K.gdActive, v)

    private suspend fun saveGdAccounts(l: List<GdAccount>) {
        ctx.vxStore.edit { it[K.gdAccounts] = Crypto.encryptString(accountsJson(l)) }
    }
    suspend fun upsertGdAccount(a: GdAccount) { saveGdAccounts(gdAccounts.first().filter { it.email != a.email } + a) }
    suspend fun updateGdAccess(email: String, access: String, expiry: Long) {
        saveGdAccounts(gdAccounts.first().map { if (it.email == email) it.copy(access = access, expiry = expiry) else it })
    }
    suspend fun removeGdAccount(email: String) { saveGdAccounts(gdAccounts.first().filter { it.email != email }) }
}

data class GdAccount(val email: String, val refresh: String, val access: String, val expiry: Long)

private fun parseAccounts(json: String): List<GdAccount> = runCatching {
    val a = org.json.JSONArray(json)
    (0 until a.length()).map {
        val o = a.getJSONObject(it)
        GdAccount(o.getString("email"), o.getString("refresh"), o.optString("access"), o.optLong("expiry"))
    }
}.getOrDefault(emptyList())

private fun accountsJson(l: List<GdAccount>): String {
    val a = org.json.JSONArray()
    l.forEach { a.put(org.json.JSONObject().put("email", it.email).put("refresh", it.refresh).put("access", it.access).put("expiry", it.expiry)) }
    return a.toString()
}
