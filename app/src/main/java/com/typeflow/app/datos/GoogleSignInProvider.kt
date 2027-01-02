package com.typeflow.app.datos

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * Obtiene una credencial de Google mediante el selector oficial de Android.
 *
 * El token ID es una credencial temporal: no se guarda en preferencias, Room, archivos ni logs.
 * Antes de considerar autenticado al usuario, el servidor de TypeFlow debe validar su firma,
 * audiencia, emisor y expiración. Esa validación y la sesión persistente se implementarán en
 * el Worker de Cloudflare; el cliente nunca debe confiar en los datos del token sin verificar.
 */
internal class GoogleSignInProvider(
    context: Context,
    private val webClientId: String
) {
    private val appContext = context.applicationContext
    private val credentialManager = CredentialManager.create(appContext)

    data class TokenResult(
        val idToken: String,
        val email: String,
        val displayName: String?,
        val photoUrl: String?
    )

    suspend fun signIn(): TokenResult {
        check(webClientId.isNotBlank()) {
            "Falta configurar el ID de cliente OAuth web de TypeFlow."
        }

        val googleOption = GetGoogleIdOption.Builder()
            .setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleOption)
            .build()

        val credential = credentialManager.getCredential(appContext, request).credential
        check(
            credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) { "Google no devolvió una credencial de inicio de sesión compatible." }

        val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
        return TokenResult(
            idToken = googleCredential.idToken,
            email = googleCredential.id,
            displayName = googleCredential.displayName,
            photoUrl = googleCredential.profilePictureUri?.toString()
        )
    }

    /** Limpia el estado local del proveedor de credenciales; no revoca la cuenta de Google. */
    suspend fun clearProviderState() {
        credentialManager.clearCredentialState(ClearCredentialStateRequest())
    }
}
