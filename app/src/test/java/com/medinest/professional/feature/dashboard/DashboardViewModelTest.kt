package com.medinest.professional.feature.dashboard

import com.medinest.professional.core.database.dao.AuditLogDao
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun exposesCountFromDatabase() = runTest(dispatcher) {
        val dao = mockk<AuditLogDao> { every { observeCount() } returns flowOf(7) }
        val vm = DashboardViewModel(dao)
        backgroundScope.launch { vm.state.collect {} }
        assertEquals(DashboardUiState.Ready(7), vm.state.value)
    }

    @Test
    fun databaseFailureShowsErrorNotFakeData() = runTest(dispatcher) {
        val dao = mockk<AuditLogDao> { every { observeCount() } returns flow { throw IllegalStateException("disk") } }
        val vm = DashboardViewModel(dao)
        backgroundScope.launch { vm.state.collect {} }
        assertTrue(vm.state.value is DashboardUiState.Error)
    }
}
