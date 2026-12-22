package com.stridewell.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stridewell.app.api.ApiResult
import com.stridewell.app.data.ActivityRepository
import com.stridewell.app.data.AuthRepository
import com.stridewell.app.data.ChatRepository
import com.stridewell.app.data.OnboardingRepository
import com.stridewell.app.data.PlanRepository
import com.stridewell.app.data.RunsRepository
import com.stridewell.app.data.SessionTokens
import com.stridewell.app.navigation.Route
import com.stridewell.app.model.OnboardingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LaunchViewModel @Inject constructor(
    private val tokenStore: SessionTokens,
    private val authRepository: AuthRepository,
    private val onboardingRepository: OnboardingRepository,
    private val planRepository: PlanRepository,
    private val chatRepository: ChatRepository,
    private val runsRepository: RunsRepository,
    private val activityRepository: ActivityRepository
) : ViewModel() {

    sealed class LaunchState {
        /** Auth check in progress — splash screen stays visible. */
        object Loading : LaunchState()
        /** No token, or token rejected — show WelcomeScreen. */
        object Unauthenticated : LaunchState()
        /** Valid token but onboarding not finished — route based on exact onboarding status. */
        data class NeedsOnboarding(val route: String) : LaunchState()
        /** Valid token and onboarding complete — route to main tab bar. */
        object Authenticated : LaunchState()
    }

    private val _state = MutableStateFlow<LaunchState>(LaunchState.Loading)
    val state: StateFlow<LaunchState> = _state.asStateFlow()

    init {
        checkAuth()
    }

    private fun checkAuth() {
        viewModelScope.launch {
            if (tokenStore.getToken() == null) {
                routeToSignIn()
                return@launch
            }

            when (val result = authRepository.me()) {
                is ApiResult.Success -> {
                    val status = result.data.onboarding_status ?: OnboardingStatus.pending
                    _state.value = if (status.isDone) {
                        LaunchState.Authenticated
                    } else {
                        LaunchState.NeedsOnboarding(resolveOnboardingRoute(status))
                    }
                }
                is ApiResult.Error -> {
                    // TokenAuthenticator clears the token when the session is rejected.
                    // Any other failure leaves it in place, so route from persisted state.
                    if (tokenStore.getToken() == null) {
                        routeToSignIn()
                    } else {
                        val onboardingDone = onboardingRepository.isOnboardingComplete()
                        _state.value = if (onboardingDone) {
                            LaunchState.Authenticated
                        } else {
                            LaunchState.NeedsOnboarding(Route.StravaConnect.path)
                        }
                    }
                }
            }
        }
    }

    private suspend fun routeToSignIn() {
        planRepository.clearInMemoryState(clearSeenVersion = true)
        chatRepository.clearInMemoryState(clearPersistedConversationId = true)
        runsRepository.reset()
        activityRepository.reset()
        onboardingRepository.reset()
        _state.value = LaunchState.Unauthenticated
    }

    /** Called after a successful sign-in to re-run the routing logic. */
    fun onSignedIn(status: OnboardingStatus?) {
        val resolvedStatus = status ?: OnboardingStatus.pending
        _state.value = if (
            resolvedStatus == OnboardingStatus.complete ||
            resolvedStatus == OnboardingStatus.skipped
        ) {
            LaunchState.Authenticated
        } else {
            LaunchState.NeedsOnboarding(Route.forOnboardingStatus(resolvedStatus))
        }
    }

    /** Called on sign-out or 401 — resets to unauthenticated. */
    fun onSignedOut() {
        _state.value = LaunchState.Unauthenticated
    }

    private suspend fun resolveOnboardingRoute(status: OnboardingStatus): String {
        if (status != OnboardingStatus.interview) {
            return Route.forOnboardingStatus(status)
        }

        return when (val result = onboardingRepository.status()) {
            is ApiResult.Success -> when {
                result.data.first_plan_version_id != null -> Route.PlanReveal.path
                result.data.intake_complete -> Route.PlanBuilding.path
                // S1 hydrates the session store and performs the resume-advance to the first
                // unsatisfied guided screen (or rests on S1 until a data-connection decision).
                else -> Route.StravaConnect.path
            }
            is ApiResult.Error -> Route.StravaConnect.path
        }
    }
}
