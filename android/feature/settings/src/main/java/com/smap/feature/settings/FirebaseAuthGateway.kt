package com.smap.feature.settings

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

data class AccountProfile(
    val uid: String,
    val email: String,
    val displayName: String,
    val photoUrl: String? = null
)

interface FirebaseAuthGateway {
    val accountFlow: StateFlow<AccountProfile?>
    suspend fun signInWithGoogleIdToken(idToken: String): Result<AccountProfile>
    fun signOut()
}

@Singleton
class DefaultFirebaseAuthGateway @Inject constructor(
    @ApplicationContext private val context: Context
) : FirebaseAuthGateway {
    private val firebaseAuth: FirebaseAuth?
        get() = if (FirebaseApp.getApps(context).isNotEmpty()) FirebaseAuth.getInstance() else null

    private val _accountFlow = MutableStateFlow(firebaseAuth?.currentUser?.toAccountProfile())
    override val accountFlow: StateFlow<AccountProfile?> = _accountFlow.asStateFlow()

    init {
        firebaseAuth?.addAuthStateListener { auth ->
            _accountFlow.value = auth.currentUser?.toAccountProfile()
        }
    }

    override suspend fun signInWithGoogleIdToken(idToken: String): Result<AccountProfile> = runCatching {
        val auth = requireNotNull(firebaseAuth) { "FirebaseApp is not initialized" }
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        val user = requireNotNull(auth.signInWithCredential(credential).await().user) {
            "Firebase user is null after Google sign-in"
        }
        user.toAccountProfile().also { _accountFlow.value = it }
    }

    override fun signOut() {
        firebaseAuth?.signOut()
        _accountFlow.value = null
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsAuthModule {
    @Binds
    @Singleton
    abstract fun bindFirebaseAuthGateway(impl: DefaultFirebaseAuthGateway): FirebaseAuthGateway
}

private fun FirebaseUser.toAccountProfile(): AccountProfile = AccountProfile(
    uid = uid,
    email = email.orEmpty(),
    displayName = displayName.orEmpty(),
    photoUrl = photoUrl?.toString()
)
