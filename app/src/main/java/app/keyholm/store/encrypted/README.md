# Encrypted store

Every store file is encrypted with AES-GCM using a random DEK.
The DEK itself is stored wrapped with AES-GCM under a KEK
derived from a device-bound, Android keystore HMAC key and a random salt.

The DEK can be rotated from settings: a new DEK is added to the keyset, every store file is
rewritten under it and the old DEK is then removed from the keyset.

The password is run through argon2id and mixed into the HMAC salt. Keyholm locks
whenever the app leaves foreground except for when picking a passkey.
After unlock, a foreground service is started in case the user picks a Keyholm
passkey from the credential manager's list.

Currently there is no salt rotation functionality.

Together this means that the store files sit on the filesystem encrypted at rest with
said DEK, which itself is protected by a key that never leaves secure
hardware. Note that both the output of the HMAC and the DEK reside in process
memory.

Keyholm does not hold secrets in these stores, only ever metadata.
