package com.expiryx

import com.expiryx.core.FirebaseAuthManager
import com.expiryx.core.NetworkResult
import com.expiryx.data.remote.dto.ConsumerProfileDto
import com.expiryx.data.remote.dto.UserDto
import com.expiryx.data.repository.AuthRepository
import com.expiryx.ui.auth.AuthViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var authRepo: AuthRepository
    private lateinit var firebaseAuthManager: FirebaseAuthManager
    private lateinit var viewModel: AuthViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        authRepo = mockk()
        firebaseAuthManager = mockk(relaxed = true) {
            every { currentUser } returns MutableStateFlow(null)
        }
        viewModel = AuthViewModel(authRepo, firebaseAuthManager)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun login_rejectsMalformedEmailBeforeCallingRepository() = runTest {
        viewModel.login("not-an-email", "Password123!")
        assertNotNull(viewModel.uiState.value.error)
    }

    @Test
    fun login_successExposesAuthenticatedRole() = runTest {
        val user = UserDto(
            id = "u-1",
            email = "jane@expiryx.test",
            role = "consumer",
            status = "active",
            emailVerified = true,
            timezone = "UTC",
            consumerProfile = ConsumerProfileDto(fullName = "Jane Doe")
        )
        coEvery { authRepo.login("jane@expiryx.test", "Password123!") } returns NetworkResult.Success(user)

        viewModel.login("jane@expiryx.test", "Password123!")
        advanceUntilIdle()

        assertEquals("consumer", viewModel.uiState.value.authenticatedRole)
    }
}
