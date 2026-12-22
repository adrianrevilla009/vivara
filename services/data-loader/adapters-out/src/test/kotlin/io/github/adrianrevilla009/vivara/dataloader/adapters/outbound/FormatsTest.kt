package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.dataloader.domain.Basis
import io.github.adrianrevilla009.vivara.dataloader.domain.Defect
import io.github.adrianrevilla009.vivara.dataloader.domain.LoadedFood
import io.github.adrianrevilla009.vivara.dataloader.domain.NutrientKey
import io.github.adrianrevilla009.vivara.dataloader.domain.Portion
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.dataloader.domain.SourceRecord
import io.github.adrianrevilla009.vivara.platform.kernel.fold
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.net.URI
import java.time.Duration
import java.util.concurrent.Executors
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The samples keep the shape of the real files, cut down to a few records. */
class FormatsTest {
    private fun zip(
        text: String,
        name: String = "foods.json",
    ) = ByteArrayOutputStream()
        .also { out ->
            ZipOutputStream(out).use {
                it.putNextEntry(ZipEntry(name))
                it.write(text.toByteArray())
            }
        }.toByteArray()

    private fun gzip(text: String) =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    private fun Format.records(file: ByteArray) =
        mutableListOf<SourceRecord>().also { read(file.inputStream(), it::add) }

    private val usda =
        """
        {"BrandedFoods": [
          {"foodClass": "Branded", "description": "OAT DRINK", "brandOwner": "ACME FOODS", "gtinUpc": "012000161155",
           "servingSize": 240.0, "servingSizeUnit": "ml", "householdServingFullText": "1 CUP", "fdcId": 2000001,
           "foodNutrients": [
             {"nutrient": {"id": 1008}, "amount": 45}, {"nutrient": {"id": 1003}, "amount": 1.05},
             {"nutrient": {"id": 1005}, "amount": 7.5}, {"nutrient": {"id": 1079}, "amount": 0.8},
             {"nutrient": {"id": 1093}, "amount": 40}, {"nutrient": {"id": 1087}, "amount": 120},
             {"nutrient": {"id": 9999}, "amount": 1}, {"nutrient": {"id": 1004}}]},
          {"foodClass": "FinalFood", "description": "Hummus, commercial", "ndbNumber": 16158, "fdcId": 321358,
           "foodNutrients": [{"nutrient": {"id": 2047}, "amount": 229}, {"nutrient": {"id": 2048}, "amount": 243}],
           "foodPortions": [
             {"value": 2.0, "amount": 2.0, "measureUnit": {"name": "tablespoon"}, "gramWeight": 33.9},
             {"amount": 1, "measureUnit": {"name": "undetermined"}, "modifier": "cup, whipped", "gramWeight": 246},
             {"amount": 1, "measureUnit": {"name": "undetermined"}, "gramWeight": 5}]},
          {"description": "Mystery", "gtinUpc": "123", "fdcId": 5, "foodNutrients": []}
        ]}
        """.trimIndent()

    @Test
    fun `USDA foods get stable ids, salt from sodium and carbohydrate without fibre`() {
        val (oat, hummus, mystery) = UsdaFormat.records(zip(usda))

        oat.sourceId shouldBe "gtin:00012000161155"
        oat.edition shouldBe 2_000_001
        listOf(oat.name, oat.brand, oat.barcode) shouldBe listOf("Oat drink", "Acme foods", "00012000161155")
        oat.basis shouldBe Basis.ML
        oat.portions shouldContainExactly listOf(Portion("1 cup", BigDecimal("240.0")))
        LoadedFood.of(oat).getOrNull()?.nutrition shouldBe
            mapOf(
                NutrientKey.ENERGY to BigDecimal("45"),
                NutrientKey.PROTEIN to BigDecimal("1.05"),
                NutrientKey.FIBER to BigDecimal("0.8"),
                NutrientKey.CARBOHYDRATE to BigDecimal("6.7"),
                NutrientKey.SALT to BigDecimal("0.1"),
                NutrientKey("calciumMg") to BigDecimal("120"),
            )
        hummus.sourceId shouldBe "ndb:16158"
        hummus.name shouldBe "Hummus, commercial"
        hummus.nutrition[NutrientKey.ENERGY] shouldBe BigDecimal("243")
        hummus.portions.map { it.label } shouldContainExactly listOf("2 tablespoon", "1 cup, whipped")
        mystery.sourceId shouldBe "fdc:5"
        mystery.nutrition shouldBe emptyMap()
    }

    @Test
    fun `a file of another shape stops the load`() {
        shouldThrow<IllegalStateException> { UsdaFormat.records(zip("{}")) }
        shouldThrow<IllegalStateException> { UsdaFormat.records(zip("[null]")) }
        shouldThrow<IllegalStateException> { UsdaFormat.records(zip("[]", name = "readme.txt")) }
        shouldThrow<IllegalStateException> { spain.records(gzip("code\tname\n")) }
        shouldThrow<IllegalStateException> { spain.records(gzip("")) }
    }

    private val spain = OpenFoodFactsFormat(setOf("en:spain"))
    private val columns =
        "code\tlast_modified_t\tproduct_name\tgeneric_name\tbrands\tcountries_tags\tserving_size\tserving_quantity" +
            "\tenergy-kcal_100g\tproteins_100g\tcalcium_100g\tvitamin-d_100g"
    private val openFoodFacts =
        listOf(
            columns,
            "8480000109262\t1700000000\tLeche entera\tLeche UHT\tHacendado,Mercadona\ten:france,en:spain" +
                "\t1 vaso (200 ml)\t200\t63\t3.1\t0.12\t0.00000075",
            "3017620422003\t1700000001\tPâte\t\tFerrero\ten:france\t\t\t539\t6.3\t\t",
            "8480000000001\t1700000002\tVacío\t\t\ten:spain\t\t\t\t\t\t",
            "8480000000002\t1700000003\tFalso en:spain\t\t\ten:spain-and-more\t\t\t10\t\t\t",
            "200\t\tGranel\tGranel\t\ten:spain\t\t\t10\tmuchas",
        ).joinToString("\n")

    @Test
    fun `Open Food Facts gives the products of a country that have an energy value`() {
        val (milk, bulk) =
            OpenFoodFactsFormat(
                setOf("en:spain"),
            ).records(gzip(openFoodFacts)).also { it.size shouldBe 2 }

        milk.sourceId shouldBe "08480000109262"
        milk.edition shouldBe 1_700_000_000
        listOf(milk.name, milk.otherName, milk.brand) shouldBe listOf("Leche entera", "Leche UHT", "Hacendado")
        milk.portions shouldContainExactly listOf(Portion("1 vaso (200 ml)", BigDecimal("200")))
        LoadedFood.of(milk).getOrNull()?.nutrition shouldBe
            mapOf(
                NutrientKey.ENERGY to BigDecimal("63"),
                NutrientKey.PROTEIN to BigDecimal("3.1"),
                NutrientKey("calciumMg") to BigDecimal("120"),
                NutrientKey("vitaminDUg") to BigDecimal("0.75"),
            )
        bulk.edition shouldBe 0
        bulk.otherName shouldBe null
        bulk.nutrition.keys shouldBe setOf(NutrientKey.ENERGY)
    }

    @Test
    fun `one product under two spellings of its code is one food`() {
        val line = "\t1\tSoup\t\t\ten:spain\t\t\t40\t\t\t"
        val foods = spain.records(gzip("$columns\n012000161155$line\n0012000161155$line"))

        foods.map { it.sourceId } shouldContainExactly List(2) { "00012000161155" }
    }

    @Test
    fun `amounts that would fill the memory only spoil their own record`() {
        fun line(energy: String) = "8480000109262\t1\tSoup\t\t\ten:spain\t\t$energy\t$energy\t\t$energy\t"
        val foods =
            spain.records(
                gzip("$columns\n${line("1e999999999")}\n${line("-1e999999999")}\n${line("1e-999999999")}"),
            )
        val usdaFood =
            UsdaFormat
                .records(
                    zip(
                        """
                        [{"description": "Soup", "fdcId": 1, "foodNutrients": [
                          {"nutrient": {"id": 1008}, "amount": 40}, {"nutrient": {"id": 1005}, "amount": 1e999999},
                          {"nutrient": {"id": 1079}, "amount": 1e-999999}, {"amount": 3}]},
                         {"description": "No id"}]
                        """.trimIndent(),
                    ),
                ).map(LoadedFood::of)

        foods.map { LoadedFood.of(it).fold({ defect -> defect }, { null }) } shouldContainExactly
            listOf(Defect.IMPOSSIBLE_AMOUNT, Defect.IMPOSSIBLE_AMOUNT, null)
        usdaFood.map { it.fold({ defect -> defect }, { null }) } shouldContainExactly
            listOf(Defect.IMPOSSIBLE_AMOUNT, Defect.NO_ID)
    }

    @Test
    fun `an endless record stops the load`() {
        val bread = "a".repeat(5_000)
        val rationed = Rationed(bread.byteInputStream(), perRecord = 3_000)

        rationed.readNBytes(2_000).size shouldBe 2_000
        rationed.next()
        rationed.readNBytes(3_000).size shouldBe 3_000
        rationed.next()
        shouldThrow<IOException> { Rationed(bread.byteInputStream(), perRecord = 3_000).readAllBytes() }
        shouldThrow<IOException> { Rationed(bread.byteInputStream(), perRecord = 0).read() }
        shouldThrow<IOException> { spain.records(gzip("$columns\n" + "a".repeat(9_000_000))) }
    }

    @Test
    fun `a download that stalls or never ends is given up`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newVirtualThreadPerTaskExecutor()
        server.createContext("/stalls") {
            it.sendResponseHeaders(200, 0)
            it.responseBody.write(1)
            it.responseBody.flush()
            Thread.sleep(60_000)
        }
        server.createContext("/large") {
            it.sendResponseHeaders(200, 0)
            it.responseBody.use { body -> body.write(ByteArray(1_000)) }
        }
        server.start()

        fun load(path: String) {
            val address = URI("http://127.0.0.1:${server.address.port}$path")
            val limits =
                FeedProperties(usda = listOf(address), mostBytes = 999, longestDownload = Duration.ofSeconds(2))
            DownloadedFeeds(limits).read(Source.USDA) { }
        }
        try {
            shouldThrow<IOException> { load("/stalls") }.message shouldContain "took longer"
            shouldThrow<IOException> { load("/large") }.message shouldContain "larger than 999"
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `files are downloaded one after another, and an answer that is no file stops the load`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        mapOf("/a.zip" to zip(usda), "/b.zip" to zip(usda)).forEach { (path, file) ->
            server.createContext(path) {
                it.sendResponseHeaders(200, file.size.toLong())
                it.responseBody.use { body -> body.write(file) }
            }
        }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        try {
            val feeds = DownloadedFeeds(FeedProperties(usda = listOf(URI("$base/a.zip"), URI("$base/b.zip"))))
            val broken = DownloadedFeeds(FeedProperties(openFoodFacts = listOf(URI("$base/missing"))))
            var count = 0

            feeds.read(Source.USDA) { count++ }

            count shouldBe 6
            feeds.offers(Source.USDA) shouldBe true
            feeds.offers(Source.OPEN_FOOD_FACTS) shouldBe false
            feeds.offers(Source.BEDCA) shouldBe false
            shouldThrow<IOException> { broken.read(Source.OPEN_FOOD_FACTS) { } }
        } finally {
            server.stop(0)
        }
    }
}
