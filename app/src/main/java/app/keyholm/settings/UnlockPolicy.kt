package app.keyholm.settings

import androidx.datastore.preferences.core.Preferences
import app.keyholm.store.encrypted.StoreProtection

enum class UnlockRequirement { None, Device, Password }

data class UnlockPolicy(
    val app: UnlockRequirement,
    val passkeys: UnlockRequirement,
)

internal fun Preferences.toUnlockPolicy(protection: StoreProtection): UnlockPolicy =
    when (protection) {
        StoreProtection.Password -> {
            UnlockPolicy(app = UnlockRequirement.Password, passkeys = UnlockRequirement.Password)
        }

        StoreProtection.Device -> {
            UnlockPolicy(
                app = if (this[SettingsKeys.appLock] ?: true) UnlockRequirement.Device else UnlockRequirement.None,
                passkeys = if (this[SettingsKeys.requireUnlock] ?: true) UnlockRequirement.Device else UnlockRequirement.None,
            )
        }
    }
