package pt.ismai.farol

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import pt.ismai.farol.data.auth.FirebaseAuthRepository
import pt.ismai.farol.data.auth.UnavailableAuthRepository
import pt.ismai.farol.data.auth.uidsAfterCleanup
import pt.ismai.farol.data.firestore.FirestoreAnalysisStore
import pt.ismai.farol.data.firestore.FirestoreApiKeyStore
import pt.ismai.farol.data.firestore.FirestoreRemoteSettings
import pt.ismai.farol.data.remote.ConfigurableTimeout
import pt.ismai.farol.data.remote.CveDbApi
import pt.ismai.farol.data.remote.DnsApi
import pt.ismai.farol.data.remote.HttpChecker
import pt.ismai.farol.data.remote.RedirectProbe
import pt.ismai.farol.data.remote.InternetDbApi
import pt.ismai.farol.data.remote.IpifyApi
import pt.ismai.farol.data.remote.PtWhoisClient
import pt.ismai.farol.data.remote.RdapApi
import pt.ismai.farol.data.remote.VirusTotalApi
import pt.ismai.farol.data.remote.createApi
import pt.ismai.farol.data.remote.createOkHttp
import pt.ismai.farol.data.repository.AnalysisRepositoryImpl
import pt.ismai.farol.data.repository.AnalysisStore
import pt.ismai.farol.data.repository.AndroidDataTexts
import pt.ismai.farol.data.repository.Checkers
import pt.ismai.farol.data.repository.GuestStore
import pt.ismai.farol.data.repository.InMemoryAnalysisStore
import pt.ismai.farol.data.repository.SettingsRepositoryImpl
import pt.ismai.farol.data.repository.farolDataStore
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.ApiKeyRepository
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.ScoreSettingsRepository
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.TrustedSitesRepository
import pt.ismai.farol.util.AndroidTexts
import pt.ismai.farol.util.Connectivity
import pt.ismai.farol.work.DailyCheckJob
import pt.ismai.farol.work.DailyCheckScheduler

private const val TAG = "Farol"
private const val KEY_WAIT_MS = 3_000L
private const val REFRESH_WAIT_MS = 15_000L
private val LAST_UID_KEY = stringPreferencesKey("last_uid")

private object NoApiKeys : ApiKeyRepository {
    override val virusTotalKey: Flow<String?> = flowOf("")
    override suspend fun setVirusTotalKey(key: String) = Unit
}

/** Manual injection. The property names are the contract with the UI. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Lives as long as the app. A failure in it (for example a DataStore error in sync) is logged, never a crash. */
    internal val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error -> Log.e(TAG, "Background work failed", error) },
    )
    private val timeout = ConfigurableTimeout()

    /** Theme and timeout are kept on the device and, with an account, in Firestore too. */
    val settings: SettingsRepository by lazy { settingsStore }

    /** The same store, seen as the score parameters. */
    val scoreSettings: ScoreSettingsRepository by lazy { settingsStore }

    /** And as the list of trusted sites. */
    val trustedSites: TrustedSitesRepository by lazy { settingsStore }

    private val settingsStore: SettingsRepositoryImpl by lazy {
        val remote = if (firebaseConfigured) FirestoreRemoteSettings(FirebaseFirestore.getInstance(), signedInUid, ::saveRefused) { firestoreStore.erasing } else null
        SettingsRepositoryImpl(appContext.farolDataStore, remote).also { repository ->
            if (remote != null) scope.launch { repository.sync() }
        }
    }

    internal val redirectProbe: RedirectProbe by lazy { RedirectProbe(okHttp) }

    val dailyCheck: DailyCheckJob by lazy { DailyCheckScheduler(appContext) }

    /** true while the device has no internet. */
    val offlineChanges: Flow<Boolean> by lazy { Connectivity(appContext).offlineChanges() }

    private val firebaseConfigured: Boolean get() = FirebaseApp.getApps(appContext).isNotEmpty()

    /** Accounts need app/google-services.json; without it the app has none. */
    val auth: AuthRepository by lazy {
        if (firebaseConfigured) {
            FirebaseAuthRepository(
                FirebaseAuth.getInstance(),
                eraseUserData = { uid -> firestoreStore.deleteAllFor(uid) },
                erasureEnded = { firestoreStore.endErasure() },
                scope = scope,
            )
        } else {
            UnavailableAuthRepository()
        }
    }

    /**
     * The signed-in account's uid, or null; shared by everything stored per account. It only changes
     * after what the previous account left on the device is gone.
     */
    private val signedInUid: Flow<String?> by lazy {
        auth.session.uidsAfterCleanup(
            lastUid = { appContext.farolDataStore.data.first()[LAST_UID_KEY] },
            clean = {
                scoreSettings.forgetScoreSettings()
                dailyCheck.disable()
                settings.setDailyCheck(false)
                trustedSites.forgetTrustedSites()
            },
            arrive = {
                scoreSettings.forgetScoreSettings()
                trustedSites.forgetTrustedSites()
                guestStore.clear()
            },
            remember = { uid ->
                appContext.farolDataStore.edit { if (uid == null) it.remove(LAST_UID_KEY) else it[LAST_UID_KEY] = uid }
            },
        ).shareIn(scope, SharingStarted.Eagerly, replay = 1)
    }

    /** The signed-in uid once the session is known and the clean-up of another account is done. */
    internal suspend fun currentUid(): String? {
        if (!firebaseConfigured) return null
        signedInUid.first()
        val session = auth.session.first { it !is AuthSession.Loading }
        return (session as? AuthSession.SignedIn)?.user?.uid
    }

    /** Brings the favorites up to date with the server, if it answers; otherwise the cache is used. */
    internal suspend fun refreshFavorites() {
        if (!firebaseConfigured) return
        try {
            withTimeoutOrNull(REFRESH_WAIT_MS) { firestoreStore.refreshFavorites() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not refresh the favorites", e)
        }
    }

    /** Refused saves of the settings and the key; the store reports its own. */
    private val refusedSaves = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private fun saveRefused() {
        refusedSaves.tryEmit(Unit)
    }

    private val firestoreStore: FirestoreAnalysisStore by lazy {
        FirestoreAnalysisStore(FirebaseFirestore.getInstance(), signedInUid)
    }

    private val guestStore = InMemoryAnalysisStore()

    /** In the signed-in account's Firestore branch; in memory for a guest, or without Firebase. */
    private val store: AnalysisStore by lazy {
        if (firebaseConfigured) {
            GuestStore(signedInUid, guestStore, firestoreStore)
        } else {
            guestStore
        }
    }

    /** The signed-in user's own VirusTotal key; without Firebase there is no account to keep one. */
    val apiKeys: ApiKeyRepository by lazy {
        if (firebaseConfigured) {
            FirestoreApiKeyStore(FirebaseFirestore.getInstance(), signedInUid, ::saveRefused) { firestoreStore.erasing }
        } else {
            NoApiKeys
        }
    }

    /** Whether the signed-in user has a key; null when no key can be kept. */
    val hasVirusTotalKey: Flow<Boolean>? by lazy {
        if (firebaseConfigured) apiKeys.virusTotalKey.filterNotNull().map { it.isNotEmpty() } else null
    }

    private val loadedKey by lazy { apiKeys.virusTotalKey.stateIn(scope, SharingStarted.Eagerly, null) }

    /** Waits a little for the key, so the first analysis after start-up does not run without it. */
    private suspend fun currentVirusTotalKey(): String =
        withTimeoutOrNull(KEY_WAIT_MS) { loadedKey.filterNotNull().first() }.orEmpty()

    private val okHttp by lazy {
        // Follows the saved timeout; a request made in the first instants uses the default.
        scope.launch { settings.timeoutSeconds.collect { timeout.seconds = it } }
        createOkHttp(timeout)
    }

    val analysisRepository: AnalysisRepository by lazy {
        val texts = AndroidDataTexts(appContext)
        val domainTexts = AndroidTexts(appContext)
        val repository = AnalysisRepositoryImpl(
            checkers = Checkers(
                dns = createApi<DnsApi>(okHttp, DnsApi.BASE_URL),
                internetDb = createApi<InternetDbApi>(okHttp, InternetDbApi.BASE_URL),
                ipify = createApi<IpifyApi>(okHttp, IpifyApi.BASE_URL),
                rdap = createApi<RdapApi>(okHttp, RdapApi.BASE_URL),
                http = HttpChecker(okHttp),
                virusTotal = createApi<VirusTotalApi>(okHttp, VirusTotalApi.BASE_URL),
                virusTotalKey = ::currentVirusTotalKey,
                texts = texts,
                ptWhois = PtWhoisClient(timeoutSeconds = { timeout.seconds }),
                domainTexts = domainTexts,
                cveDb = createApi<CveDbApi>(okHttp, CveDbApi.BASE_URL),
            ),
            connectivity = Connectivity(appContext),
            texts = texts,
            store = store,
            domainTexts = domainTexts,
            scoreSettings = { scoreSettings.scoreSettings.first() },
        )
        object : AnalysisRepository by repository {
            override val saveFailures = merge(store.saveFailures, refusedSaves)
        }
    }

    // Last, so everything above exists: the clean-up between accounts runs from the start.
    init {
        if (firebaseConfigured) signedInUid
    }
}
