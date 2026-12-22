package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.KeepTargets
import io.github.adrianrevilla009.vivara.nutrition.domain.Activity
import io.github.adrianrevilla009.vivara.nutrition.domain.Aim
import io.github.adrianrevilla009.vivara.nutrition.domain.Body
import io.github.adrianrevilla009.vivara.nutrition.domain.DailyGoal
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Sex
import io.github.adrianrevilla009.vivara.nutrition.domain.Split
import io.github.adrianrevilla009.vivara.nutrition.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal

data class GoalMessage(
    val energyKcal: BigDecimal?,
    val proteinG: BigDecimal?,
    val carbohydrateG: BigDecimal?,
    val fatG: BigDecimal?,
)

data class SplitMessage(
    val proteinPercent: Int?,
    val carbohydratePercent: Int?,
    val fatPercent: Int?,
)

data class ProposalRequest(
    val sex: String?,
    val age: Int?,
    val heightCm: BigDecimal?,
    val weightKg: BigDecimal?,
    val activity: String?,
    val aim: String?,
    val split: SplitMessage?,
)

/** Implements the targets of `contracts/openapi/nutrition/v1.yaml`. */
@RestController
class TargetController(
    private val targets: KeepTargets,
) {
    @PutMapping("/v1/targets/{from}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun set(
        context: RequestContext,
        @PathVariable from: String,
        @RequestBody request: GoalMessage,
    ) = targets.set(context, Target(parsed("from") { diaryDate(from) }, request.toGoal())).orRefuse()

    @DeleteMapping("/v1/targets/{from}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable from: String,
    ) = targets.remove(context, parsed("from") { diaryDate(from) }).orRefuse("target")

    /** Only calculates: the measures are neither stored nor logged. */
    @PostMapping("/v1/target-proposals")
    fun propose(
        @RequestBody request: ProposalRequest,
    ): GoalMessage = request.toBody().propose(choice<Aim>(request.aim, "/aim"), request.split.toSplit()).toMessage()
}

private fun GoalMessage.toGoal(): DailyGoal {
    val amounts =
        mapOf(
            NutrientKey.ENERGY to energyKcal,
            NutrientKey.PROTEIN to proteinG,
            NutrientKey.CARBOHYDRATE to carbohydrateG,
            NutrientKey.FAT to fatG,
        )
    val known = amounts.mapNotNull { (key, amount) -> amount?.let { key to it } }.toMap()
    return DailyGoal.of(known).orWrong("", "needs energyKcal and the three macros, no more than a day of eating")
}

internal fun DailyGoal.toMessage() =
    GoalMessage(
        nutrients[NutrientKey.ENERGY],
        nutrients[NutrientKey.PROTEIN],
        nutrients[NutrientKey.CARBOHYDRATE],
        nutrients[NutrientKey.FAT],
    )

private fun ProposalRequest.toBody() =
    Body(
        sex = choice<Sex>(sex, "/sex"),
        age = age?.takeIf { it in Body.ADULTS }.orWrong("/age", "must be the age of an adult"),
        heightCm = heightCm?.takeIf { it in Body.HEIGHTS }.orWrong("/heightCm"),
        weightKg = weightKg?.takeIf { it in Body.WEIGHTS }.orWrong("/weightKg"),
        activity = choice<Activity>(activity, "/activity"),
    )

private fun SplitMessage?.toSplit(): Split =
    if (this == null) {
        Split.BALANCED
    } else {
        val split = runCatching { Split(proteinPercent.orZero(), carbohydratePercent.orZero(), fatPercent.orZero()) }
        split.getOrNull().orWrong("/split", "must add up to 100")
    }

private fun Int?.orZero() = this ?: 0

private inline fun <reified E : Enum<E>> choice(
    text: String?,
    pointer: String,
): E = enumValues<E>().find { it.name == text }.orWrong(pointer)
