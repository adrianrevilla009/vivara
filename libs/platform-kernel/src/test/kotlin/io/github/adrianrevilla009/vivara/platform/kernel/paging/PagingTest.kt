package io.github.adrianrevilla009.vivara.platform.kernel.paging

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PagingTest {
    @Test
    fun `cursor is opaque but must be present and bounded`() {
        Cursor("abc").toString() shouldBe "abc"
        shouldThrow<IllegalArgumentException> { Cursor(" ") }
        shouldThrow<IllegalArgumentException> { Cursor("a".repeat(Cursor.MAX_LENGTH + 1)) }
    }

    @Test
    fun `page size stays within limits`() {
        PageSize(1).value shouldBe 1
        PageSize(PageSize.MAX).value shouldBe PageSize.MAX
        shouldThrow<IllegalArgumentException> { PageSize(0) }
        shouldThrow<IllegalArgumentException> { PageSize(PageSize.MAX + 1) }
    }

    @Test
    fun `a default request starts at the beginning with the default size`() {
        val request = PageRequest()
        request.after.shouldBeNull()
        request.size shouldBe PageSize.DEFAULT
    }

    @Test
    fun `a page knows whether it is the last and maps its items`() {
        val page = Page(listOf(1, 2), Cursor("next"))
        page.isLast.shouldBeFalse()
        page.map { it * 2 } shouldBe Page(listOf(2, 4), Cursor("next"))
        Page(emptyList<Int>(), null).isLast.shouldBeTrue()
    }
}
