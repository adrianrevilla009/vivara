package io.github.adrianrevilla009.vivara.platform.privacy

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import org.springframework.core.io.InputStreamResource
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.DELETE_ON_CLOSE
import java.security.Principal

/** What this service holds about the signed-in person, in every tenant. */
@RestController
class PersonalDataController(
    private val service: String,
    private val data: PersonalData,
) {
    // Through a file, so that a slow reader holds no database connection and a long history no memory.
    @GetMapping("/v1/me/data")
    fun export(person: Principal): ResponseEntity<InputStreamResource> {
        val file = Files.createTempFile("export", ".json")
        val written = runCatching { write(ActorId.parse(person.name), file) }
        written.onFailure { Files.deleteIfExists(file) }.getOrThrow()
        val content = InputStreamResource(Files.newInputStream(file, DELETE_ON_CLOSE))
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(content)
    }

    private fun write(
        person: ActorId,
        file: Path,
    ) = Files.newBufferedWriter(file).use { out ->
        var current: String? = null
        out.write("{\"service\":\"$service\",\"sections\":{")
        data.export(person) { section, json ->
            when (current) {
                section -> out.write(",")
                null -> out.write("\"$section\":[")
                else -> out.write("],\"$section\":[")
            }
            current = section
            out.write(json)
        }
        out.write(if (current == null) "}}" else "]}}")
    }
}
