package com.hermes.android.security

import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallLayout
import com.hermes.android.data.repository.ToolCallVerbosity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable

/**
 * Passphrase-encrypted settings & server-profile backup/restore codec for Android SAF.
 *
 * Security invariant: bearer tokens, refresh tokens, and mTLS private keys are NEVER included
 * in [DiaktorBackupPayload]. Only server metadata (name, URLs, SPKI pins, default profile)
 * and UI/client preferences are exported.
 */
object EncryptedBackupCodec {
    private const val FORMAT_VERSION = "diaktor-backup-v1"
    private const val KDF_ALGO = "PBKDF2WithHmacSHA256"
    private const val KDF_ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    @Serializable
    data class BackupServerProfile(
        val serverId: String,
        val serverName: String,
        val defaultProfile: String = "default",
        val profileScope: String = "host",
        val endpoints: List<EndpointDescriptor> = emptyList(),
    )

    @Serializable
    data class BackupSettingsSnapshot(
        val themeSource: String = ThemeSource.SYNC_WITH_SERVER.name,
        val themePolarity: String = ThemePolarity.SYSTEM.name,
        val previewSkinName: String? = null,
        val pureBlackOled: Boolean = false,
        val flatNoGlow: Boolean = false,
        val hideComposerMic: Boolean = false,
        val softWrapDiffs: Boolean = true,
        val thinkingVerbosity: String = ThinkingVerbosity.SUMMARY.name,
        val toolCallVerbosity: String = ToolCallVerbosity.COMPACT.name,
        val toolCallLayout: String = ToolCallLayout.COLLAPSED_GROUP.name,
        val toolCallsExpandedByDefault: Boolean = false,
        val smartStartEnabled: Boolean = false,
        val smartStartInstruction: String = com.hermes.android.protocol.model.SmartStartSeedBuilder.DEFAULT_INSTRUCTION,
        val smartRepliesEnabled: Boolean = true,
        val voiceEnginePreference: String = "auto",
        val voiceInputMode: String = "HANDS_FREE",
        val voiceVadSpeed: String = "BALANCED",
        val voiceEarconsEnabled: Boolean = true,
        val preferredVoiceProfile: String? = null,
        val notifyChatTurnEnd: Boolean = true,
        val cronNotificationMode: String = com.hermes.android.data.repository.CronNotificationMode.OFF.name,
        val uiDesignStyle: String = com.hermes.android.ui.theme.UiDesignStyle.AUTO.name,
        val hapticsEnabled: Boolean = true,
        val modelPresets: Map<String, com.hermes.android.ui.state.ModelPreset> = emptyMap(),
        val starredModels: Set<String> = emptySet(),
        val readingPreferences: com.hermes.android.ui.theme.ReadingPreferences = com.hermes.android.ui.theme.ReadingPreferences.DEFAULT,
        val shortAnswersEnabled: Boolean = false,
        val customThemes: List<com.hermes.android.ui.theme.CustomTheme> = emptyList(),
    ) {
        companion object {
            fun fromSettings(s: SettingsRepository.Settings): BackupSettingsSnapshot = BackupSettingsSnapshot(
                themeSource = s.themeSource.name,
                themePolarity = s.themePolarity.name,
                previewSkinName = s.previewSkinName,
                pureBlackOled = s.pureBlackOled,
                flatNoGlow = s.flatNoGlow,
                hideComposerMic = s.hideComposerMic,
                softWrapDiffs = s.softWrapDiffs,
                thinkingVerbosity = s.thinkingVerbosity.name,
                toolCallVerbosity = s.toolCallVerbosity.name,
                toolCallLayout = s.toolCallLayout.name,
                toolCallsExpandedByDefault = s.toolCallsExpandedByDefault,
                smartStartEnabled = s.smartStartEnabled,
                smartStartInstruction = s.smartStartInstruction,
                smartRepliesEnabled = s.smartRepliesEnabled,
                voiceEnginePreference = s.voiceEnginePreference,
                voiceInputMode = s.voiceInputMode,
                voiceVadSpeed = s.voiceVadSpeed,
                voiceEarconsEnabled = s.voiceEarconsEnabled,
                preferredVoiceProfile = s.preferredVoiceProfile,
                notifyChatTurnEnd = s.notifyChatTurnEnd,
                cronNotificationMode = s.cronNotificationMode.name,
                uiDesignStyle = s.uiDesignStyle.name,
                hapticsEnabled = s.hapticsEnabled,
                modelPresets = s.modelPresets,
                starredModels = s.starredModels,
                readingPreferences = s.readingPreferences,
                shortAnswersEnabled = s.shortAnswersEnabled,
                customThemes = s.customThemes,
            )
        }
    }

    @Serializable
    data class DiaktorBackupPayload(
        val version: Int = 1,
        val exportedAtMs: Long = System.currentTimeMillis(),
        val servers: List<BackupServerProfile> = emptyList(),
        val settings: BackupSettingsSnapshot = BackupSettingsSnapshot(),
    )

    @Serializable
    private data class EncryptedEnvelope(
        val format: String = FORMAT_VERSION,
        val kdf: String = KDF_ALGO,
        val iterations: Int = KDF_ITERATIONS,
        val salt: String,
        val iv: String,
        val ciphertext: String,
    )

    data class BackupDiffPreview(
        val payload: DiaktorBackupPayload,
        val serversToAdd: List<String>,
        val serversToUpdate: List<String>,
        val changedSettings: List<String>,
    )

    fun encrypt(payload: DiaktorBackupPayload, passphrase: String): ByteArray {
        require(passphrase.length >= 6) { "Passphrase must be at least 6 characters" }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val key = deriveAesKey(passphrase, salt, KDF_ITERATIONS)
        val plaintext = HermesJson.encodeToString(DiaktorBackupPayload.serializer(), payload)
            .toByteArray(StandardCharsets.UTF_8)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(FORMAT_VERSION.toByteArray(StandardCharsets.UTF_8))
            val ciphertext = cipher.doFinal(plaintext)
            val env = EncryptedEnvelope(
                format = FORMAT_VERSION,
                kdf = KDF_ALGO,
                iterations = KDF_ITERATIONS,
                salt = Base64.getEncoder().encodeToString(salt),
                iv = Base64.getEncoder().encodeToString(iv),
                ciphertext = Base64.getEncoder().encodeToString(ciphertext),
            )
            HermesJson.encodeToString(EncryptedEnvelope.serializer(), env).toByteArray(StandardCharsets.UTF_8)
        } finally {
            plaintext.fill(0)
        }
    }

    fun decrypt(encryptedBytes: ByteArray, passphrase: String): Result<DiaktorBackupPayload> = runCatching {
        val env = HermesJson.decodeFromString(
            EncryptedEnvelope.serializer(),
            String(encryptedBytes, StandardCharsets.UTF_8),
        )
        require(env.format == FORMAT_VERSION) { "Unsupported backup format: ${env.format}" }
        require(env.kdf == KDF_ALGO) { "Unsupported backup KDF: ${env.kdf}" }
        require(env.iterations in 10_000..1_000_000) { "Invalid KDF iteration count" }
        val salt = Base64.getDecoder().decode(env.salt)
        val iv = Base64.getDecoder().decode(env.iv)
        require(salt.size == SALT_BYTES) { "Invalid KDF salt length" }
        require(iv.size == IV_BYTES) { "Invalid AES-GCM IV length" }
        val ciphertext = Base64.getDecoder().decode(env.ciphertext)
        val key = deriveAesKey(passphrase, salt, env.iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(env.format.toByteArray(StandardCharsets.UTF_8))
        val plaintext = cipher.doFinal(ciphertext)
        try {
            HermesJson.decodeFromString(DiaktorBackupPayload.serializer(), String(plaintext, StandardCharsets.UTF_8))
        } finally {
            plaintext.fill(0)
        }
    }

    fun computeDiff(
        incoming: DiaktorBackupPayload,
        existingServerIds: Set<String>,
        currentSettings: BackupSettingsSnapshot,
    ): BackupDiffPreview {
        val toAdd = mutableListOf<String>()
        val toUpdate = mutableListOf<String>()
        for (srv in incoming.servers) {
            val label = srv.serverName.ifBlank { srv.serverId }
            if (srv.serverId in existingServerIds) toUpdate += label else toAdd += label
        }
        val changes = mutableListOf<String>()
        val next = incoming.settings
        if (next.themeSource != currentSettings.themeSource) changes += "Theme source → ${next.themeSource}"
        if (next.themePolarity != currentSettings.themePolarity) changes += "Theme polarity → ${next.themePolarity}"
        if (next.previewSkinName != currentSettings.previewSkinName) changes += "Skin → ${next.previewSkinName ?: "Host default"}"
        if (next.pureBlackOled != currentSettings.pureBlackOled) changes += "Pure-Black OLED → ${if (next.pureBlackOled) "On" else "Off"}"
        if (next.flatNoGlow != currentSettings.flatNoGlow) changes += "Flat / No-Glow → ${if (next.flatNoGlow) "On" else "Off"}"
        if (next.hideComposerMic != currentSettings.hideComposerMic) changes += "Hide composer mic → ${if (next.hideComposerMic) "On" else "Off"}"
        if (next.softWrapDiffs != currentSettings.softWrapDiffs) changes += "Soft-wrap diffs → ${if (next.softWrapDiffs) "On" else "Off"}"
        if (next.thinkingVerbosity != currentSettings.thinkingVerbosity) changes += "Thinking verbosity → ${next.thinkingVerbosity}"
        if (next.toolCallVerbosity != currentSettings.toolCallVerbosity) changes += "Tool verbosity → ${next.toolCallVerbosity}"
        if (next.toolCallLayout != currentSettings.toolCallLayout) changes += "Tool layout → ${next.toolCallLayout}"
        if (next.toolCallsExpandedByDefault != currentSettings.toolCallsExpandedByDefault) changes += "Tools expanded → ${if (next.toolCallsExpandedByDefault) "On" else "Off"}"
        if (next.smartStartEnabled != currentSettings.smartStartEnabled || next.smartStartInstruction != currentSettings.smartStartInstruction) {
            changes += "Smart Start → ${if (next.smartStartEnabled) "On" else "Off"}"
        }
        if (next.smartRepliesEnabled != currentSettings.smartRepliesEnabled) changes += "Smart Replies → ${if (next.smartRepliesEnabled) "On" else "Off"}"
        if (next.voiceEnginePreference != currentSettings.voiceEnginePreference) changes += "Voice engine → ${next.voiceEnginePreference}"
        if (next.voiceInputMode != currentSettings.voiceInputMode) changes += "Voice input mode → ${next.voiceInputMode}"
        if (next.voiceVadSpeed != currentSettings.voiceVadSpeed) changes += "Voice VAD speed → ${next.voiceVadSpeed}"
        if (next.voiceEarconsEnabled != currentSettings.voiceEarconsEnabled) changes += "Voice earcons → ${if (next.voiceEarconsEnabled) "On" else "Off"}"
        if (next.preferredVoiceProfile != currentSettings.preferredVoiceProfile) changes += "Voice profile → ${next.preferredVoiceProfile ?: "Follow active"}"
        if (next.notifyChatTurnEnd != currentSettings.notifyChatTurnEnd) changes += "Live chat reply alerts → ${if (next.notifyChatTurnEnd) "On" else "Off"}"
        if (next.cronNotificationMode != currentSettings.cronNotificationMode) changes += "Cron run alerts → ${next.cronNotificationMode}"
        if (next.uiDesignStyle != currentSettings.uiDesignStyle) changes += "UI Style → ${next.uiDesignStyle}"
        if (next.hapticsEnabled != currentSettings.hapticsEnabled) changes += "Haptics → ${if (next.hapticsEnabled) "On" else "Off"}"
        if (next.modelPresets != currentSettings.modelPresets) changes += "Model presets → ${next.modelPresets.size} saved"
        if (next.starredModels != currentSettings.starredModels) changes += "Starred models → ${next.starredModels.size} saved"
        if (next.readingPreferences.normalized() != currentSettings.readingPreferences.normalized()) {
            changes += "Reading typography → ${next.readingPreferences.bodyFont.label} (${(next.readingPreferences.textScale * 100).toInt()}%)"
        }
        if (next.shortAnswersEnabled != currentSettings.shortAnswersEnabled) {
            changes += "Short answers → ${if (next.shortAnswersEnabled) "On" else "Off"}"
        }
        if (next.customThemes != currentSettings.customThemes) {
            changes += "Custom themes → ${next.customThemes.size} saved"
        }
        return BackupDiffPreview(
            payload = incoming,
            serversToAdd = toAdd,
            serversToUpdate = toUpdate,
            changedSettings = changes,
        )
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            val raw = SecretKeyFactory.getInstance(KDF_ALGO).generateSecret(spec).encoded
            try {
                SecretKeySpec(raw, "AES")
            } finally {
                raw.fill(0)
            }
        } finally {
            chars.fill('\u0000')
            spec.clearPassword()
        }
    }
}
