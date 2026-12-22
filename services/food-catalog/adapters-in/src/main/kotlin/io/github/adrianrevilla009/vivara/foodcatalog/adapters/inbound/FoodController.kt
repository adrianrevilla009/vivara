package io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.FindFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.ManageOwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.SearchText
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.net.URI

/** Implements `contracts/openapi/food-catalog/v1.yaml`. */
@RestController
class FoodController(
    private val find: FindFoods,
    private val manage: ManageOwnFoods,
) {
    @GetMapping("/v1/foods")
    fun search(
        context: RequestContext,
        @RequestParam q: String,
        @RequestParam(defaultValue = "20") limit: Int,
    ): FoodListResponse {
        val text = SearchText.of(q).orInvalid("q")
        val most = limit.takeIf { it in 1..MAX_LIMIT }.orInvalid("limit")
        return FoodListResponse(find.search(context, text, most).map { it.toResponse() })
    }

    @GetMapping("/v1/foods/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ): FoodResponse = find.find(context, foodId(id)).orNotFound()

    @GetMapping("/v1/barcodes/{code}")
    fun withBarcode(
        context: RequestContext,
        @PathVariable code: String,
    ): FoodResponse = find.withBarcode(context, Barcode.of(code).orInvalid("code")).orNotFound()

    @PostMapping("/v1/foods")
    fun add(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: AddFoodRequest,
    ): ResponseEntity<AddedResponse> {
        val idempotencyKey = parsed("Idempotency-Key") { IdempotencyKey(key) }
        val id = manage.add(context, idempotencyKey, request.toFacts(), request.shared == true).orRefuse()
        return ResponseEntity.created(URI("/v1/foods/$id")).body(AddedResponse(id.value))
    }

    @DeleteMapping("/v1/foods/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) = manage.remove(context, foodId(id)).orRefuse()

    private fun foodId(id: String) = parsed("id") { FoodId.parse(id) }

    private companion object {
        const val MAX_LIMIT = 50
    }
}
