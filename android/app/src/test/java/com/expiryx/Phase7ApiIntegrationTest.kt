package com.expiryx

import com.expiryx.core.NetworkResult
import com.expiryx.core.SessionManager
import com.expiryx.core.safeApiCall
import com.expiryx.data.local.ExpiryXDao
import com.expiryx.data.remote.AuthInterceptor
import com.expiryx.data.remote.ExpiryXApi
import com.expiryx.data.remote.dto.*
import com.expiryx.data.repository.ConsumerRepository
import com.expiryx.data.repository.DealRepository
import com.expiryx.data.repository.RecognitionRepository
import com.expiryx.data.repository.SellerRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class Phase7ApiIntegrationTest {

    private fun httpException(code: Int, jsonBody: String): HttpException {
        val body = jsonBody.toResponseBody("application/json".toMediaType())
        val resp = retrofit2.Response.error<Any>(code, body)
        return HttpException(resp)
    }

    @Test
    fun safeApiCall_mapsBackendErrorsTimeoutsAndOfflineStates() = runTest {
        val parsed = safeApiCall<String> {
            throw httpException(409, """{"error":{"code":"CONFLICT","message":"Duplicate barcode"}}""")
        }
        assertTrue(parsed is NetworkResult.Error)
        assertEquals("Duplicate barcode", (parsed as NetworkResult.Error).message)
        assertEquals(409, parsed.code)

        val unauth = safeApiCall<String> { throw httpException(401, "{}") }
        assertEquals(401, (unauth as NetworkResult.Error).code)
        assertTrue(unauth.message.contains("Session expired", ignoreCase = true))

        val forbidden = safeApiCall<String> { throw httpException(403, "{}") }
        assertEquals(403, (forbidden as NetworkResult.Error).code)

        val rateLimited = safeApiCall<String> { throw httpException(429, "{}") }
        assertTrue((rateLimited as NetworkResult.Error).message.contains("Too many requests", ignoreCase = true))

        val timeout = safeApiCall<String> { throw SocketTimeoutException("timed out") }
        assertTrue((timeout as NetworkResult.Error).message.contains("timed out", ignoreCase = true))

        val offline = safeApiCall<String> { throw UnknownHostException("api.expiryx.app") }
        assertTrue((offline as NetworkResult.Error).message.contains("offline", ignoreCase = true))

        val io = safeApiCall<String> { throw IOException("broken pipe") }
        assertTrue((io as NetworkResult.Error).message.contains("Network unavailable", ignoreCase = true))
    }

    @Test(expected = CancellationException::class)
    fun safeApiCall_rethrowsCancellationException() = runTest {
        safeApiCall<String> { throw CancellationException("cancelled") }
    }

    @Test
    fun authInterceptor_skipsPublicEndpointsIncludingFirebaseAndInjectsProtectedBearer() {
        val sessionManager = mockk<SessionManager>()
        coEvery { sessionManager.getAccessToken() } returns "jwt-access-123"
        val interceptor = AuthInterceptor(sessionManager)

        fun execute(url: String): Request {
            val captured = slot<Request>()
            val chain = mockk<Interceptor.Chain>()
            val original = Request.Builder().url(url).build()
            every { chain.request() } returns original
            every { chain.proceed(capture(captured)) } answers {
                Response.Builder()
                    .request(captured.captured)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .build()
            }
            interceptor.intercept(chain)
            return captured.captured
        }

        val firebaseReq = execute("http://10.0.2.2:8000/api/v1/auth/firebase")
        assertNull(firebaseReq.header("Authorization"))

        val loginReq = execute("http://10.0.2.2:8000/api/v1/auth/login")
        assertNull(loginReq.header("Authorization"))

        val protectedReq = execute("http://10.0.2.2:8000/api/v1/consumer/products")
        assertEquals("Bearer jwt-access-123", protectedReq.header("Authorization"))
    }

    @Test
    fun recognitionRepository_wiresParseTextBarcodeAndOcrEndpoints() = runTest {
        val api = mockk<ExpiryXApi>()
        val repo = RecognitionRepository(api)

        val expectedParse = RecognitionResultDto(
            engine = "on_device_text_parser",
            productName = "Amul Milk",
            brand = "Amul",
            categoryName = "Beverages",
            expiryDate = "2027-05-31",
            expiryConfidence = "medium",
            hasAmbiguousDates = true,
            requiresManualConfirmation = true,
            overallConfidenceScore = 0.72f
        )
        coEvery { api.parseRecognizedText(any()) } returns expectedParse

        val parseRes = repo.parseText(rawText = "AMUL\nMilk\nEXP 05/2027")
        assertTrue(parseRes is NetworkResult.Success)
        assertTrue((parseRes as NetworkResult.Success).data.requiresManualConfirmation)
        assertEquals("Beverages", parseRes.data.categoryName)

        val expectedBarcode = RecognitionBarcodeLookupDto(
            found = true,
            barcode = "8901030895555",
            normalizedBarcode = "8901030895555",
            name = "Tropicana Orange Juice",
            source = "open_food_facts",
            isChecksumValid = true
        )
        coEvery { api.recognitionBarcodeLookup(any()) } returns expectedBarcode
        val bcRes = repo.lookupBarcode("8901030895555", mode = "consumer")
        assertTrue(bcRes is NetworkResult.Success)
        assertEquals("open_food_facts", (bcRes as NetworkResult.Success).data.source)

        coEvery { api.recognizeProductImage(any(), any()) } returns expectedParse
        val ocrRes = repo.recognizeImage("label.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        assertTrue(ocrRes is NetworkResult.Success)
        coVerify(exactly = 1) { api.recognizeProductImage(any(), any()) }
    }

    @Test
    fun consumerRepository_syncsCacheAndHandlesProfileAndCrud() = runTest {
        val api = mockk<ExpiryXApi>()
        val dao = mockk<ExpiryXDao>(relaxed = true)
        val repo = ConsumerRepository(api, dao)

        val product = ConsumerProductDto(
            id = "p-1",
            name = "Milk",
            expiryDate = "2027-01-20",
            quantity = "1",
            unit = "L",
            outcome = "active",
            daysUntilExpiry = 20,
            expiryStatus = "fresh"
        )
        coEvery { api.getConsumerProducts(null, null, null, "expiry_date", "asc", 1, 50) } returns
            PaginatedResponse(items = listOf(product), total = 1, page = 1, pageSize = 50, totalPages = 1)
        coEvery { api.getConsumerProfile() } returns ConsumerProfileSelfDto(
            userId = "u-1",
            email = "c@example.com",
            fullName = "Jane"
        )

        val listRes = repo.getProducts()
        assertTrue(listRes is NetworkResult.Success)
        assertEquals(1, (listRes as NetworkResult.Success).data.size)
        coVerify(exactly = 1) { dao.clearConsumerProducts() }
        coVerify(exactly = 1) { dao.insertConsumerProducts(any()) }

        val profileRes = repo.getProfile()
        assertTrue(profileRes is NetworkResult.Success)
        assertEquals("Jane", (profileRes as NetworkResult.Success).data.fullName)
    }

    @Test
    fun sellerAndDealRepositories_coverOrdersFavoritesBatchesAndProfiles() = runTest {
        val api = mockk<ExpiryXApi>()
        val dao = mockk<ExpiryXDao>(relaxed = true)
        val sellerRepo = SellerRepository(api, dao)
        val dealRepo = DealRepository(api, dao)

        val order = OrderDto(
            id = "ord-1",
            itemName = "Milk Deal",
            quantity = "2",
            unitPrice = "40.00",
            totalPrice = "80.00",
            fulfillmentType = "pickup",
            status = "pending",
            createdAt = "2026-12-30T10:00:00Z"
        )
        coEvery { api.getOrderDetail("ord-1") } returns order
        coEvery { api.removeFavorite("deal-1") } returns FavoriteToggleDto("deal-1", false)
        coEvery { api.trackRecentlyViewed("deal-1") } returns MessageResponse("ok")
        coEvery { api.getSellerProfile() } returns SellerProfileSelfDto(
            userId = "s-1",
            email = "s@example.com",
            businessName = "Fresh Mart",
            ownerName = "Sam"
        )
        coEvery { api.updateBatch("b-1", any()) } returns InventoryBatchDto(
            id = "b-1",
            inventoryId = "inv-1",
            batchNumber = "B1",
            expiryDate = "2027-02-01",
            initialQuantity = "10",
            quantity = "8",
            soldQuantity = "2",
            damagedQuantity = "0",
            removedQuantity = "0",
            purchasePrice = "30.00",
            sellingPrice = "45.00",
            stockStatus = "in_stock",
            daysUntilExpiry = 30,
            expiryStatus = "fresh"
        )

        val ordRes = sellerRepo.getOrderDetail("ord-1")
        assertTrue(ordRes is NetworkResult.Success)
        assertEquals("ord-1", (ordRes as NetworkResult.Success).data.id)

        val sProfRes = sellerRepo.getSellerProfile()
        assertTrue(sProfRes is NetworkResult.Success)
        assertEquals("Fresh Mart", (sProfRes as NetworkResult.Success).data.businessName)

        val batchRes = sellerRepo.updateBatch("b-1", BatchUpdateRequest(quantity = "8"))
        assertTrue(batchRes is NetworkResult.Success)
        assertEquals("8", (batchRes as NetworkResult.Success).data.quantity)

        val unfavRes = dealRepo.removeFavorite("deal-1")
        assertTrue(unfavRes is NetworkResult.Success)
        assertFalse((unfavRes as NetworkResult.Success).data.isFavorite)

        val viewRes = dealRepo.trackRecentlyViewed("deal-1")
        assertTrue(viewRes is NetworkResult.Success)
    }
}
