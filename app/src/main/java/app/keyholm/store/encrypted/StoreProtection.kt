package app.keyholm.store.encrypted

sealed interface StoreProtection {
    data object Device : StoreProtection

    data object Password : StoreProtection
}

enum class StoreStatus { Open, Locked }

class NewPassword(
    val chars: CharArray,
)

sealed interface PasswordOutcome {
    data object Done : PasswordOutcome

    data object WrongPassword : PasswordOutcome

    data object KeyLost : PasswordOutcome

    data object Failed : PasswordOutcome
}
