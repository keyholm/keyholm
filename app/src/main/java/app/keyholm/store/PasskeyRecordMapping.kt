package app.keyholm.store

import app.keyholm.ctap.CredentialId
import app.keyholm.ctap.CredentialUser
import app.keyholm.ctap.RelyingParty
import app.keyholm.ctap.RpId
import app.keyholm.ctap.UserHandle
import app.keyholm.ctap.WebAuthnAlgorithm
import app.keyholm.keystore.KeySecurityLevel
import app.keyholm.store.proto.CoseAlgorithmProto
import app.keyholm.store.proto.DiscoverabilityProto
import app.keyholm.store.proto.HybridRequesterProto
import app.keyholm.store.proto.KeySecurityLevelProto
import app.keyholm.store.proto.KeystoreProto
import app.keyholm.store.proto.PasskeyRecordProto
import app.keyholm.store.proto.PrfProto
import app.keyholm.store.proto.RelyingPartyProto
import app.keyholm.store.proto.UserProto
import app.keyholm.webauthn.PackageName

private fun CoseAlgorithmProto.toWebAuthnAlgorithm(): WebAuthnAlgorithm =
    when (this) {
        CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ES256 -> {
            WebAuthnAlgorithm.ES256
        }

        CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ED25519 -> {
            WebAuthnAlgorithm.ED25519
        }

        CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ML_DSA_65 -> {
            WebAuthnAlgorithm.ML_DSA_65
        }

        CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ML_DSA_87 -> {
            WebAuthnAlgorithm.ML_DSA_87
        }

        CoseAlgorithmProto.UNRECOGNIZED -> {
            throw StoredRecordException("unrecognized COSE algorithm in stored passkey")
        }
    }

private fun WebAuthnAlgorithm.toCoseAlgorithmProto(): CoseAlgorithmProto =
    when (this) {
        WebAuthnAlgorithm.ES256 -> CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ES256
        WebAuthnAlgorithm.ED25519 -> CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ED25519
        WebAuthnAlgorithm.ML_DSA_65 -> CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ML_DSA_65
        WebAuthnAlgorithm.ML_DSA_87 -> CoseAlgorithmProto.COSE_ALGORITHM_PROTO_ML_DSA_87
    }

private fun KeySecurityLevelProto.toKeySecurityLevel(): KeySecurityLevel =
    when (this) {
        KeySecurityLevelProto.KEY_SECURITY_LEVEL_PROTO_STRONGBOX -> {
            KeySecurityLevel.StrongBox
        }

        KeySecurityLevelProto.KEY_SECURITY_LEVEL_PROTO_TRUSTED_ENVIRONMENT -> {
            KeySecurityLevel.TrustedEnvironment
        }

        KeySecurityLevelProto.UNRECOGNIZED -> {
            throw StoredRecordException("unrecognized security level in stored passkey")
        }
    }

private fun KeySecurityLevel.toProto(): KeySecurityLevelProto =
    when (this) {
        KeySecurityLevel.StrongBox -> {
            KeySecurityLevelProto.KEY_SECURITY_LEVEL_PROTO_STRONGBOX
        }

        KeySecurityLevel.TrustedEnvironment -> {
            KeySecurityLevelProto.KEY_SECURITY_LEVEL_PROTO_TRUSTED_ENVIRONMENT
        }
    }

private fun DiscoverabilityProto.isDiscoverable(): Boolean =
    when (this) {
        DiscoverabilityProto.DISCOVERABILITY_PROTO_DISCOVERABLE -> {
            true
        }

        DiscoverabilityProto.DISCOVERABILITY_PROTO_NON_DISCOVERABLE -> {
            false
        }

        DiscoverabilityProto.UNRECOGNIZED -> {
            throw StoredRecordException("unrecognized discoverability in stored passkey")
        }
    }

private fun HybridRequesterProto.Initiation.toDomain(): HybridInitiation =
    when (this) {
        HybridRequesterProto.Initiation.QR_CODE -> HybridInitiation.QR_CODE
        HybridRequesterProto.Initiation.NFC -> HybridInitiation.NFC
        HybridRequesterProto.Initiation.UNRECOGNIZED -> throw StoredRecordException("unrecognized hybrid initiation in stored passkey")
    }

private fun HybridInitiation.toProto(): HybridRequesterProto.Initiation =
    when (this) {
        HybridInitiation.QR_CODE -> HybridRequesterProto.Initiation.QR_CODE
        HybridInitiation.NFC -> HybridRequesterProto.Initiation.NFC
    }

private fun PasskeyRecordProto.Builder.setRequester(requester: Requester): PasskeyRecordProto.Builder =
    when (requester) {
        is Requester.App -> setCallingPackage(requester.packageName.value)
        is Requester.Hybrid -> setHybrid(HybridRequesterProto.newBuilder().setInitiation(requester.initiation.toProto()))
    }

internal fun RelyingPartyProto.toDomain(): RelyingParty = RelyingParty(id = RpId(id), name = name.takeUnless { it == id }.orEmpty())

internal fun PasskeyRecordProto.toDomain(): PasskeyRecord =
    PasskeyRecord(
        credentialId = CredentialId(credentialId),
        rp = rp.toDomain(),
        user =
            CredentialUser(
                handle = UserHandle(user.handle),
                name = user.name,
                displayName = user.displayName,
            ),
        signCount = signCount,
        requester =
            when (requesterCase) {
                PasskeyRecordProto.RequesterCase.CALLING_PACKAGE -> Requester.App(PackageName(callingPackage))

                PasskeyRecordProto.RequesterCase.HYBRID -> Requester.Hybrid(hybrid.initiation.toDomain())

                PasskeyRecordProto.RequesterCase.REQUESTER_NOT_SET, null -> throw StoredRecordException(
                    "missing requester in stored passkey",
                )
            },
        createdAt = createdAt.toInstant(),
        keystore =
            PasskeyRecord.Keystore(
                coseAlgorithm = keystore.coseAlgorithm.toWebAuthnAlgorithm(),
                securityLevel = keystore.securityLevel.toKeySecurityLevel(),
                publicKeySpki = keystore.publicKeySpki,
                prfSecurityLevel =
                    if (keystore.hasPrf()) keystore.prf.securityLevel.toKeySecurityLevel() else null,
            ),
        lifecycle =
            if (hasPendingDeleteAt()) {
                RecordLifecycle.PendingDelete(pendingDeleteAt.toInstant())
            } else {
                RecordLifecycle.Active
            },
        lastUsedAt = lastUsedAt.toInstant(),
        likelyInvalid = likelyInvalid,
        discoverable = discoverability.isDiscoverable(),
    )

internal fun PasskeyRecord.toProto(): PasskeyRecordProto {
    val keystoreBuilder =
        KeystoreProto
            .newBuilder()
            .setCoseAlgorithm(keystore.coseAlgorithm.toCoseAlgorithmProto())
            .setSecurityLevel(keystore.securityLevel.toProto())
            .setPublicKeySpki(keystore.publicKeySpki)
    keystore.prfSecurityLevel?.let {
        keystoreBuilder.prf = PrfProto.newBuilder().setSecurityLevel(it.toProto()).build()
    }

    val builder =
        PasskeyRecordProto
            .newBuilder()
            .setCredentialId(credentialId.b64)
            .setRp(RelyingPartyProto.newBuilder().setId(rp.id.value).setName(rp.name))
            .setUser(
                UserProto
                    .newBuilder()
                    .setHandle(user.handle.b64)
                    .setName(user.name)
                    .setDisplayName(user.displayName),
            ).setSignCount(signCount)
            .setRequester(requester)
            .setCreatedAt(createdAt.toTimestamp())
            .setKeystore(keystoreBuilder)
            .setLastUsedAt(lastUsedAt.toTimestamp())
            .setLikelyInvalid(likelyInvalid)
            .setDiscoverability(
                if (discoverable) {
                    DiscoverabilityProto.DISCOVERABILITY_PROTO_DISCOVERABLE
                } else {
                    DiscoverabilityProto.DISCOVERABILITY_PROTO_NON_DISCOVERABLE
                },
            )
    if (lifecycle is RecordLifecycle.PendingDelete) builder.pendingDeleteAt = lifecycle.at.toTimestamp()
    return builder.build()
}
