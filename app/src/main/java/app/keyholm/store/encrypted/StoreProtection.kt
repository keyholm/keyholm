package app.keyholm.store.encrypted

sealed interface StoreProtection {
    data object Device : StoreProtection

    data object Password : StoreProtection
}

enum class StoreStatus { Open, Locked }

class NewPassword(
    val chars: CharArray,
)

sealed interface PasswordFailure {
    data object WrongPassword : PasswordFailure

    data object KeyLost : PasswordFailure

    data object Failed : PasswordFailure
}
