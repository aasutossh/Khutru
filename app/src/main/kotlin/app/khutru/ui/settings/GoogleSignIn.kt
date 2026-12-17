package app.khutru.ui.settings

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import app.khutru.sync.SyncException
import app.khutru.ui.i18n.t
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import java.security.SecureRandom

/** A Google ID token and the raw nonce whose SHA-256 is inside it (Supabase checks the pair). */
class GoogleToken(val idToken: String, val nonce: String, val email: String)

/**
 * Shows Google's account picker (Android's Credential Manager) and returns the chosen account's ID token for
 * [clientId], the project's Web client ID. Null when the person closes the picker. [context] must be an Activity.
 */
suspend fun googleSignIn(context: Context, clientId: String): GoogleToken? {
    val raw = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    val hashed = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).setNonce(hashed).build())
        .build()
    return try {
        val cred = CredentialManager.create(context).getCredential(context, request).credential
        if (cred !is CustomCredential || cred.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
            throw SyncException(t("Google sign-in didn't work. Use an email code instead."))
        val g = GoogleIdTokenCredential.createFrom(cred.data)
        GoogleToken(g.idToken, raw, g.id)
    } catch (e: GetCredentialCancellationException) {
        null
    } catch (e: NoCredentialException) {
        throw SyncException(t("No Google account on this phone. Use an email code instead."))
    } catch (e: GetCredentialException) {
        throw SyncException(t("Google sign-in didn't work. Use an email code instead."))
    }
}
