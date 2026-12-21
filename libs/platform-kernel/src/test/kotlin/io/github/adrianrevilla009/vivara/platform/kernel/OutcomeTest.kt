package io.github.adrianrevilla009.vivara.platform.kernel

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OutcomeTest {
    private val success: Outcome<String, Int> = Outcome.success(2)
    private val failure: Outcome<String, Int> = Outcome.failure("boom")

    @Test
    fun `map transforms a success and leaves a failure untouched`() {
        success.map { it * 10 } shouldBe Outcome.Success(20)
        failure.map { it * 10 } shouldBe Outcome.Failure("boom")
    }

    @Test
    fun `mapError transforms a failure and leaves a success untouched`() {
        failure.mapError { it.length } shouldBe Outcome.Failure(4)
        success.mapError { it.length } shouldBe Outcome.Success(2)
    }

    @Test
    fun `flatMap chains successes and short-circuits on the first failure`() {
        success.flatMap { Outcome.success(it + 1) } shouldBe Outcome.Success(3)
        success.flatMap { Outcome.failure("later") } shouldBe Outcome.Failure("later")
        failure.flatMap { Outcome.success(it + 1) } shouldBe Outcome.Failure("boom")
    }

    @Test
    fun `fold reaches exactly one branch`() {
        success.fold({ "failed: $it" }, { "got $it" }) shouldBe "got 2"
        failure.fold({ "failed: $it" }, { "got $it" }) shouldBe "failed: boom"
    }

    @Test
    fun `getOrNull returns the value or null`() {
        success.getOrNull() shouldBe 2
        failure.getOrNull().shouldBeNull()
    }
}
