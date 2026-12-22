package com.stridewell.app.ui.auth

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.stridewell.app.api.AuthApi
import com.stridewell.app.api.AuthInterceptor
import com.stridewell.app.api.ChatApi
import com.stridewell.app.api.FakeSessionTokens
import com.stridewell.app.api.OnboardingApi
import com.stridewell.app.api.PlanApi
import com.stridewell.app.api.RunsApi
import com.stridewell.app.api.SessionRefresher
import com.stridewell.app.api.StravaApi
import com.stridewell.app.api.TokenAuthenticator
import com.stridewell.app.api.UnauthorizedInterceptor
import com.stridewell.app.api.appJson
import com.stridewell.app.data.ActivityRepository
import com.stridewell.app.data.AuthRepository
import com.stridewell.app.data.ChatRepository
import com.stridewell.app.data.OnboardingRepository
import com.stridewell.app.data.PlanRepository
import com.stridewell.app.data.RunsRepository
import com.stridewell.app.model.OnboardingStatus
import com.stridewell.app.navigation.Route
import com.stridewell.app.ui.auth.LaunchViewModel.LaunchState
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit

/** Runs the launch check over the real client chain, which decides when a session is dead. */
@OptIn(ExperimentalCoroutinesApi::class)
class LaunchViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var dataDir: File
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var retrofit: Retrofit
    private lateinit var onboardingRepository: OnboardingRepository
    private lateinit var authRepository: AuthRepository
    private lateinit var planRepository: PlanRepository
    private lateinit var chatRepository: ChatRepository
    private lateinit var activityRepository: ActivityRepository
    private val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val tokens = FakeSessionTokens()
    private val unauthorized = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        server = MockWebServer().apply { start() }
        dataDir = Files.createTempDirectory("launch-view-model").toFile()
        dataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) {
            File(dataDir, "launch.preferences_pb")
        }
        val refresher = SessionRefresher(
            tokenStore = tokens,
            json = appJson,
            baseUrl = server.url("/").toString().trimEnd('/'),
            sleep = { },
        )
        retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(
                OkHttpClient.Builder()
                    .addInterceptor(AuthInterceptor(tokens, refresher))
                    .addInterceptor(UnauthorizedInterceptor(tokens, unauthorized))
                    .authenticator(TokenAuthenticator(tokens, unauthorized, refresher))
                    .build()
            )
            .addConverterFactory(appJson.asConverterFactory("application/json".toMediaType()))
            .build()
        onboardingRepository = OnboardingRepository(
            retrofit.create(OnboardingApi::class.java),
            retrofit.create(StravaApi::class.java),
            dataStore
        )
        authRepository = AuthRepository(retrofit.create(AuthApi::class.java), tokens, onboardingRepository)
        planRepository = PlanRepository(retrofit.create(PlanApi::class.java), dataStore)
        chatRepository = ChatRepository(retrofit.create(ChatApi::class.java), dataStore)
        activityRepository = ActivityRepository(dataStore)
    }

    @After
    fun tearDown() {
        server.shutdown()
        dataStoreScope.cancel()
        dataDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun respond(vararg codes: Int) =
        codes.forEach { server.enqueue(MockResponse().setResponseCode(it)) }

    private fun respondWithStatus(status: OnboardingStatus) =
        server.enqueue(MockResponse().setBody("""{"id":"user_abc","onboarding_status":"$status"}"""))

    private fun respondWithSession() {
        val expiresAt = System.currentTimeMillis() / 1000 + 3600
        server.enqueue(
            MockResponse().setBody(
                """{"token":"access_v2","user_id":"user_abc","refresh_token":"refresh_v2","expires_at":$expiresAt}"""
            )
        )
    }

    private suspend fun launchResult(): LaunchState {
        val viewModel = LaunchViewModel(
            tokenStore = tokens,
            authRepository = authRepository,
            onboardingRepository = onboardingRepository,
            planRepository = planRepository,
            chatRepository = chatRepository,
            runsRepository = RunsRepository(retrofit.create(RunsApi::class.java), dataStore),
            activityRepository = activityRepository
        )
        return withTimeout(10_000) { viewModel.state.first { it != LaunchState.Loading } }
    }

    private suspend fun signIn() {
        val viewModel = SignInViewModel(authRepository, tokens, planRepository, chatRepository, activityRepository)
        viewModel.signIn("runner@example.com", "password")
        withTimeout(10_000) { viewModel.uiState.first { it.signedIn == true } }
    }

    private fun assertSessionKept() {
        assertFalse("session must survive", tokens.cleared)
        assertEquals("access_v1", tokens.getToken())
        assertEquals("refresh_v1", tokens.getRefreshToken())
        assertTrue("must not navigate to sign-in", unauthorized.replayCache.isEmpty())
    }

    @Test
    fun `a server error keeps the session and opens the app`() = runBlocking {
        onboardingRepository.markComplete()

        for (code in listOf(503, 500, 429)) {
            respond(code)
            assertEquals("status $code", LaunchState.Authenticated, launchResult())
            assertSessionKept()
        }
    }

    @Test
    fun `a server error during onboarding keeps the session and resumes onboarding`() = runBlocking {
        respond(503)

        assertEquals(LaunchState.NeedsOnboarding(Route.StravaConnect.path), launchResult())
        assertSessionKept()
    }

    @Test
    fun `an unreadable response keeps the session`() = runBlocking {
        onboardingRepository.markComplete()
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html></html>"))

        assertEquals(LaunchState.Authenticated, launchResult())
        assertSessionKept()
    }

    @Test
    fun `a 401 whose refresh cannot complete keeps the session`() = runBlocking {
        onboardingRepository.markComplete()
        respond(401, 503, 503, 503)

        assertEquals(LaunchState.Authenticated, launchResult())
        assertEquals("the 401 and three refresh attempts", 4, server.requestCount)
        assertSessionKept()
    }

    @Test
    fun `a rejected session routes to sign-in`() = runBlocking {
        onboardingRepository.markComplete()
        respond(401, 401)

        assertEquals(LaunchState.Unauthenticated, launchResult())
        assertTrue("session must be cleared", tokens.cleared)
        assertNull(tokens.getToken())
    }

    @Test
    fun `finished onboarding is remembered from the last successful launch`() = runBlocking {
        for (status in listOf(OnboardingStatus.complete, OnboardingStatus.skipped)) {
            onboardingRepository.reset()
            respondWithStatus(status)
            assertEquals(LaunchState.Authenticated, launchResult())

            respond(503)
            assertEquals("$status, then a 503", LaunchState.Authenticated, launchResult())
        }
    }

    @Test
    fun `finished onboarding is remembered from sign-in`() = runBlocking {
        tokens.clearToken()
        respondWithSession()
        respondWithStatus(OnboardingStatus.complete)
        signIn()

        respond(503)
        assertEquals(LaunchState.Authenticated, launchResult())
        assertEquals("access_v2", tokens.getToken())
    }

    @Test
    fun `an account still in onboarding does not inherit the last account's finished state`() = runBlocking {
        onboardingRepository.markComplete()
        onboardingRepository.saveConversationId("conv_1")
        tokens.clearToken()
        respondWithSession()
        respondWithStatus(OnboardingStatus.pending)
        signIn()

        respond(503)
        assertEquals(LaunchState.NeedsOnboarding(Route.StravaConnect.path), launchResult())
        assertEquals("resume data is kept", "conv_1", onboardingRepository.getConversationId())
    }

    @Test
    fun `a launch without a session forgets the last account's finished state`() = runBlocking {
        onboardingRepository.markComplete()
        tokens.clearToken()

        assertEquals(LaunchState.Unauthenticated, launchResult())
        assertFalse(onboardingRepository.isOnboardingComplete())
    }
}
