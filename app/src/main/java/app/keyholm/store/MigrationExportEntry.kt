package app.keyholm.store

import android.net.Uri
import app.keyholm.ctap.RpId
import app.keyholm.util.B64
import arrow.core.Either
import arrow.core.NonEmptyList
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import arrow.core.toNonEmptyListOrNull
import co.touchlab.kermit.Logger
import com.upokecenter.cbor.CBORException
import com.upokecenter.cbor.CBORObject
import com.upokecenter.cbor.CBORType
import kotlinx.serialization.Serializable

@Serializable
data class MigrationExportEntry(
    val rpId: RpId,
    val rpName: String,
    val userName: String,
    val displayName: String,
    val createdAt: Long,
)

private const val MIGRATION_URI_SCHEME = "keyholm"
private const val MIGRATION_URI_HOST = "migrate"
private const val MIGRATION_URI_PARAM = "d"

// More than enough to hold a QR code
private const val MAX_ENCODED_LENGTH = 8 * 1024

private const val CBOR_INDEX_RP_ID = 0
private const val CBOR_INDEX_USER_NAME = 1
private const val CBOR_INDEX_DISPLAY_NAME = 2
private const val CBOR_INDEX_CREATED_AT = 3
private const val CBOR_INDEX_RP_NAME = 4
private const val CBOR_ENTRY_FIELDS = 5

private fun MigrationExportEntry.toCbor(): CBORObject =
    CBORObject
        .NewArray()
        .Add(rpId.value)
        .Add(userName)
        .Add(displayName)
        .Add(createdAt)
        .Add(rpName)

private fun CBORObject.toMigrationExportEntry(): MigrationExportEntry {
    require(size() == CBOR_ENTRY_FIELDS) { "a migration entry has ${size()} fields, expected $CBOR_ENTRY_FIELDS" }
    return MigrationExportEntry(
        rpId = RpId(get(CBOR_INDEX_RP_ID).AsString()),
        rpName = get(CBOR_INDEX_RP_NAME).AsString(),
        userName = get(CBOR_INDEX_USER_NAME).AsString(),
        displayName = get(CBOR_INDEX_DISPLAY_NAME).AsString(),
        createdAt = get(CBOR_INDEX_CREATED_AT).AsInt64Value(),
    )
}

fun migrationExportUri(entries: List<MigrationExportEntry>): String {
    val array = CBORObject.NewArray()
    entries.forEach { array.Add(it.toCbor()) }
    val encoded = B64.enc(array.EncodeToBytes())
    return "$MIGRATION_URI_SCHEME://$MIGRATION_URI_HOST?$MIGRATION_URI_PARAM=$encoded"
}

sealed interface MigrationImportFailure {
    data object NotAMigrationLink : MigrationImportFailure

    data object Malformed : MigrationImportFailure
}

fun migrationImportEntries(
    log: Logger,
    uri: Uri,
): Either<MigrationImportFailure, NonEmptyList<MigrationExportEntry>> =
    either {
        ensure(uri.scheme == MIGRATION_URI_SCHEME && uri.host == MIGRATION_URI_HOST) { MigrationImportFailure.NotAMigrationLink }
        val encoded = ensureNotNull(uri.getQueryParameter(MIGRATION_URI_PARAM)) { MigrationImportFailure.Malformed }
        ensure(encoded.length <= MAX_ENCODED_LENGTH) { MigrationImportFailure.Malformed }
        val entries =
            try {
                val array = CBORObject.DecodeFromBytes(B64.dec(encoded))
                require(array.type == CBORType.Array) { "the migration payload is not a CBOR array" }
                (0 until array.size()).map { array.get(it).toMigrationExportEntry() }
            } catch (e: CBORException) {
                log.w(e) { "the migration link isn't valid CBOR" }
                raise(MigrationImportFailure.Malformed)
            } catch (e: IllegalArgumentException) {
                log.w(e) { "the migration link isn't valid base64url, or an entry is malformed" }
                raise(MigrationImportFailure.Malformed)
            }
        ensureNotNull(entries.toNonEmptyListOrNull()) { MigrationImportFailure.Malformed }
    }

data class ImportResult(
    val imported: Int,
    val skipped: Int,
)

fun migrationImportResultMessage(result: ImportResult): String =
    "Imported ${result.imported} account${if (result.imported == 1) "" else "s"}" +
        if (result.skipped > 0) {
            ", skipped ${result.skipped} duplicate${if (result.skipped == 1) "" else "s"}"
        } else {
            ""
        } + "."
