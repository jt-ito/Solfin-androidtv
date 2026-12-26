package org.jellyfin.androidtv.util.coil

import coil3.disk.DiskCache
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class BrokenCacheInterceptorTests : FunSpec({
	val error = mockk<ErrorResult>()
	val success = mockk<SuccessResult>()

	fun chain() = mockk<Interceptor.Chain> {
		every { request.diskCacheKey } returns null
		every { request.data } returns "http://server/picture"
	}

	test("a stored picture that can't be shown is thrown away and loaded again") {
		val cache = mockk<DiskCache> { every { remove("http://server/picture") } returns true }
		val chain = chain()
		coEvery { chain.proceed() } returnsMany listOf(error, success)

		BrokenCacheInterceptor { cache }.intercept(chain) shouldBe success
	}

	test("other cards with the same picture load it again too") {
		val cache = mockk<DiskCache> { every { remove(any()) } returnsMany listOf(true, false) }
		val interceptor = BrokenCacheInterceptor { cache }

		repeat(2) {
			val chain = chain()
			coEvery { chain.proceed() } returnsMany listOf(error, success)
			interceptor.intercept(chain) shouldBe success
		}
	}

	test("a failed download is not tried again") {
		val cache = mockk<DiskCache> { every { remove(any()) } returns false }
		val chain = chain()
		coEvery { chain.proceed() } returns error

		BrokenCacheInterceptor { cache }.intercept(chain) shouldBe error
		coVerify(exactly = 1) { chain.proceed() }
	}

	test("a picture that can be shown stays stored") {
		val cache = mockk<DiskCache>()
		val chain = chain()
		coEvery { chain.proceed() } returns success

		BrokenCacheInterceptor { cache }.intercept(chain) shouldBe success
		verify(exactly = 0) { cache.remove(any()) }
	}
})
