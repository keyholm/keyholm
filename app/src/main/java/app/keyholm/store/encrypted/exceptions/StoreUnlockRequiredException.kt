package app.keyholm.store.encrypted.exceptions

import java.io.IOException

class StoreUnlockRequiredException : IOException("the stores need the password")
