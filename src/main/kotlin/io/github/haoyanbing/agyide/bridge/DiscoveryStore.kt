package io.github.haoyanbing.agyide.bridge

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import io.github.haoyanbing.agyide.model.InstanceRecord
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

class DiscoveryStore(
    private val baseDir: Path = resolveDefaultBaseDir(),
) {
    private val gson: Gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().serializeNulls().create()
    private val instancesDir: Path = baseDir.resolve("instances")

    fun instanceFile(pid: Long): Path = instancesDir.resolve("$pid.json")

    fun writeInstance(record: InstanceRecord) {
        ensurePrivateDir(baseDir)
        ensurePrivateDir(instancesDir)

        val target = instanceFile(record.pid)
        val tmp = instancesDir.resolve("${record.pid}.${UUID.randomUUID()}.tmp")
        val content = gson.toJson(record) + "\n"
        Files.writeString(tmp, content, StandardCharsets.UTF_8)
        setOwnerOnlyFilePermissions(tmp)
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun removeInstance(pid: Long) {
        runCatching { Files.deleteIfExists(instanceFile(pid)) }
    }

    private fun ensurePrivateDir(dir: Path) {
        Files.createDirectories(dir)
        runCatching {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
        }
    }

    private fun setOwnerOnlyFilePermissions(file: Path) {
        runCatching {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
        }
    }

    companion object {
        fun resolveDefaultBaseDir(): Path {
            val override = System.getenv("AGY_IDE_HOME")?.trim()
            if (!override.isNullOrEmpty()) {
                return Path.of(override).toAbsolutePath().normalize()
            }
            return Path.of(System.getProperty("user.home"), ".agy-ide").toAbsolutePath().normalize()
        }
    }
}
