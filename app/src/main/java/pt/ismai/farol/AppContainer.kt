package pt.ismai.farol

import pt.ismai.farol.data.remote.CveDbApi
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import pt.ismai.farol.data.auth.FirebaseAuthRepository
import pt.ismai.farol.data.auth.UnavailableAuthRepository
import pt.ismai.farol.data.firestore.FirestoreAnalysisStore
import pt.ismai.farol.data.firestore.FirestoreApiKeyStore
import pt.ismai.farol.data.firestore.FirestoreRemoteSettings
import pt.ismai.farol.data.remote.ConfigurableTimeout
import pt.ismai.farol.data.remote.DnsApi
import pt.ismai.farol.data.remote.HttpChecker
import pt.ismai.farol.data.remote.InternetDbApi
import pt.ismai.farol.data.remote.PtWhoisClient
import pt.ismai.farol.data.remote.IpifyApi
import pt.ismai.farol.data.remote.RdapApi
import pt.ismai.farol.data.remote.VirusTotalApi
import pt.ismai.farol.data.remote.createApi
import pt.ismai.farol.data.remote.createOkHttp
import pt.ismai.farol.data.repository.AnalysisRepositoryImpl
import pt.ismai.farol.data.repository.Checkers
import pt.ismai.farol.data.repository.AndroidDataTexts
import pt.ismai.farol.data.repository.AnalysisStore
import pt.ismai.farol.data.repository.InMemoryAnalysisStore
import pt.ismai.farol.data.repository.SettingsRepositoryImpl
import pt.ismai.farol.data.repository.farolDataStore
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.ApiKeyRepository
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.ScoreSettingsRepository
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.util.Connectivity
import pt.ismai.farol.work.DailyCheckJob
import pt.ismai.farol.work.DailyCheckScheduler
import pt.ismai.farol.util.AndroidTexts

private const val TAG = "Farol"
private const val KEY_WAIT_MS = 3_000L

private object NoApiKeys : ApiKeyRepository {
    override val virusTotalKey: Flow<String?> = flowOf("")
    override suspend fun setVirusTotalKey(key: String) = Unit
}

/** Manual injection. The property names are the contract with the UI. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Lives as long as the app. A failure in it (for example a DataStore error in sync) is logged, never a crash. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error -> Log.e(TAG, "Background work failed", error) },
    )
    private val timeout = ConfigurableTimeout()

    /** Theme and timeout are kept on the device and, with an account, in Firestore too. */
    val settings: SettingsRepository by lazy { settingsStore }

    /** The same store, seen as the score parameters. */
    val scoreSettings: ScoreSettingsRepository by lazy { settingsStore }

    private val settingsStore: SettingsRepositoryImpl by lazy {
        val remote = if (firebaseConfigured) FirestoreRemoteSettings(FirebaseFirestore.getInstance(), signedInUid) { firestoreStore.erasing } else null
        SettingsRepositoryImpl(appContext.farolDataStore, remote).also { repository ->
            if (remote != null) scope.launch { repository.sync() }
        }
    }

    val dailyCheck: DailyCheckJob by lazy { DailyCheckScheduler(appContext) }

    /** true while the device has no internet. */
    val offlineChanges: Flow<Boolean> by lazy { Connectivity(appContext).offlineChanges() }

    private val firebaseConfigured: Boolean get() = FirebaseApp.getApps(appContext).isNotEmpty()

    /** Accounts need app/google-services.json; without it the app runs with no sign-in gate. */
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

    /** The signed-in account's uid, or null; shared by everything stored per account. */
    private val signedInUid by lazy {
        auth.session.map { (it as? AuthSession.SignedIn)?.user?.uid }.distinctUntilChanged()
    }

    private val firestoreStore: FirestoreAnalysisStore by lazy {
        FirestoreAnalysisStore(FirebaseFirestore.getInstance(), signedInUid)
    }

    /** History and favorites: in the signed-in account's Firestore branch, or in memory without Firebase. */
    private val store: AnalysisStore by lazy {
        if (firebaseConfigured) {
            firestoreStore
        } else {
            InMemoryAnalysisStore()
        }
    }

    /** The signed-in user's own VirusTotal key; without Firebase there is no account to keep one. */
    val apiKeys: ApiKeyRepository by lazy {
        if (firebaseConfigured) {
            FirestoreApiKeyStore(FirebaseFirestore.getInstance(), signedInUid) { firestoreStore.erasing }
        } else {
            NoApiKeys
        }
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
        AnalysisRepositoryImpl(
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
    }
}
