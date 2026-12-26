# <img src="docs/title.svg" alt="Keyholm" width="164">

<table>
  <tr>
    <td width="16%" align="center">
      <a href="docs/screenshots/main.png"><img src="docs/screenshots/main.png" alt="Main screen" width="100%"></a>
    </td>
    <td width="16%" align="center">
      <a href="docs/screenshots/create-1.png"><img src="docs/screenshots/create-1.png" alt="Create step 1" width="100%"></a>
    </td>
    <td width="16%" align="center">
      <a href="docs/screenshots/create-2a.png"><img src="docs/screenshots/create-2a.png" alt="Create step 2" width="100%"></a>
    </td>
    <td width="16%" align="center">
      <a href="docs/screenshots/create-2b.png"><img src="docs/screenshots/create-2b.png" alt="Create step 2 with attestation" width="100%"></a>
    </td>
    <td width="16%" align="center">
      <a href="docs/screenshots/settings-1.png"><img src="docs/screenshots/settings-1.png" alt="Settings 1" width="100%"></a>
    </td>
    <td width="16%" align="center">
      <a href="docs/screenshots/settings-2.png"><img src="docs/screenshots/settings-2.png" alt="Settings 2" width="100%"></a>
    </td>
  </tr>
  <tr>
    <td align="center"></td>
    <td></td>
    <td></td>
    <td></td>
    <td></td>
  </tr>
</table>

## Features

Keyholm is all about single-device passkeys (i.e. client-side discoverable credentials)
whose private key is protected by secure hardware.

You can never export or sync these passkeys.

Think of Keyholm as a way to activate the built-in security key on your phone.

- target devices: phones with secure hardware (including Pixels)
- no `INTERNET` permission
- no Google Play Services ever
- takes advantage of latest Android version/APIs
- allows extensive control over particulars of what credentials it creates and how.
  - supports ES256: it's the only EC, StrongBox-backed algorithm
  - supports Ed25519: it's not NIST, it's fast and safe but TEE-only
  - supports ML-DSA: post-quantum! but Android 17 and TEE-only
- supports `android-key` attestation
- supports PRF extension
- metadata/state encrypted at rest
- password protection for Keyholm (experimental)
- uses `QUERY_ALL_PACKAGES` in order to display icons for apps that were denied passkey usage
- _account list_ export/import
  - for making it marginally easier to switch devices
  - remember all keys still need to be manually recreated on the new device
- avoids doing any crypto and instead leans on
  - Android Keystore
  - Tink for encrypting stores
  - `snow` and otherwise Rust for PXP crypto/noise channel
- Scan a QR code to authenticate on other machines (experimental)
  - CTAP 2.3 **BLE-only** hybrid support (now known as PXP)
    - Only requires Nearby devices aka Bluetooth permissions.
    - BLE is the only option, without `INTERNET` we can't use the websocket tunnel
  - Note that BLE transport is rather new so client support is still
    incomplete
    - Android to Android should work
    - [Chrome on desktop doesn't support it yet](https://issues.chromium.org/issues/493286564)
    - Supported by and tested with [linux-credentials/credentialsd](https://github.com/linux-credentials/credentialsd)
  - Claims `FIDO_2_1` and `FIDO_2_3` but just like Chromium's hybrid authenticator without:
    - `pinUvAuthToken` (PIN/UV auth protocol) - already protected by Noise channel
    - `hmac-secret` - needs above so we use Chromium's `prf` extension instead
    - `authenticatorSelection` - the QR scan already selects the device.
  - Must be enabled in settings

## Releases

[<img src="docs/badge_obtainium.png"
  alt="Get it on Obtainium" width="161" height="48">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.keyholm%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fkeyholm%2Fkeyholm%22%2C%22author%22%3A%22keyholm%22%2C%22name%22%3A%22Keyholm%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22%5Ekeyholm%5C%5C%5C%5C.apk%24%5C%22%2C%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D)
&nbsp; &nbsp; &nbsp; &nbsp;
[<img src="docs/badge_f-droid.png"
  alt="Get it on F-Droid"
  height="48">](https://f-droid.org/packages/app.keyholm)

Releases are done via GitHub workflows, see the releases themselves for how to
verify provenance of the artifacts.

### F-Droid

Remember that F-Droid releases are significantly delayed. GitHub APKs
and F-Droid APKs are signed with the same key so you can switch back and forth!

### Verification

Keyholm releases are signed, starting with v0.5.0, with a hybrid post-quantum v3.2 signature
(ECDSA P-384 and ML-DSA-87).
Android 17 and above recognize these signatures while older versions fall back to
the purely classical signature (ECDSA P-256). The new signature block still allows rollbacks
for now, so either signature is enough to permit an update.

Verify APK signatures with
[apksigner](https://developer.android.com/tools/apksigner#options-verify):

```
apksigner verify --print-certs -v keyholm.apk
```

The output should include:

```
Verifies
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v3.2 scheme (APK Signature Scheme v3.2): true
```

and the signers should be these certificates:

```
V3.2 Hybrid Classical Signer: certificate DN: CN=Keyholm
V3.2 Hybrid Classical Signer: certificate SHA-256 digest: 778c2f8d9826c2a0256a1edc73f3d23f95ac09ee55c190822657840bc54946e3
V3.2 Hybrid PQC Signer: certificate DN: CN=Keyholm
V3.2 Hybrid PQC Signer: certificate SHA-256 digest: 5d8b0fdd8229c8992b20edd7b5c57f61e2a809b8674aa0c95aa01b44c0318e34
V3.0 Signer: certificate DN: CN=Keyholm
V3.0 Signer: certificate SHA-256 digest: 9185c957794a7ff443f5bd453b1c913d80bad0d09d14882e1df281c681f0a92e
```

## Building

This project doesn't use `gradlew`. Install `mise` then:

```
mise exec -- gradle assembleDebug
# Debug keys but release build
mise exec -- gradle assembleStaging
```

## Security

### Settings

Settings are protected by default by device credentials/biometrics/password so they
cannot be modified through the app without authorization.

### Metadata

Optionally, even _showing_ the accounts for a given site can be protected
by credentials/biometrics/password.

Keyholm's state is solely metadata about the keys it manages. That includes a
list of users at RPs that the Keyholm user has access to.

### Key material

Passkey private keys are themselves encrypted with a key that lives on secure hardware.
Signing with the passkey private key is protected by device credentials/biometrics at the
hardware level. Even `root` cannot get at the private key material.

### Threats

#### Filesystem dump

Keyholm encrypts the stores at rest so a simple filesystem dump reveals nothing.

But no matter how Keyholm manages its state, the worst a filesystem dump could reveal
is the metadata, like a list of users at which sites you have access to.

#### Unlocked device UI access

Device credentials/biometrics are required by default to open Keyholm
and can be required to even see the list of passkeys for a given site,
so given simple physical access to the device, Keyholm UI protection
is always at least device credential/biometrics.
The app and its data can be also be protected with a password.

#### Root

`root` can do whatever it wants with Keyholm, its memory and its files.
That means it can trick you, it could prompt you to authenticate
and sign whatever it wants with your passkeys.

Besides extracting all metadata, this means the worst case is probably
getting you to authorize key usage and using that authorization to forward
access to your account.

Additionally, every _public key_ is enumerable and those public keys
are the ones known by the RPs. So if an attacker knows what
_public keys_ they're looking for and your device is `root` compromised,
there's no mechanism to protect that list of _public keys_. They don't need
Keyholm's metadata to connect you with that user/site.

However, `root` cannot get to the passkey private key material or extract it.

## Roadmap

### Security

- Biometrics/device credential for store encryption

### NFC PXP initiation

I don't know of a client that implements it but it's possible to use NFC instead
of scanning a QR code to authenticate on another machine. I'd like to support
this.

### `age` keys over PXP

See [#55](https://github.com/keyholm/keyholm/issues/55)

### UX

Translations if anybody wants them.

## License

Copyright (C) 2026 Michael Beaumont

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, version 3.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program. If not, see <https://www.gnu.org/licenses/>.
