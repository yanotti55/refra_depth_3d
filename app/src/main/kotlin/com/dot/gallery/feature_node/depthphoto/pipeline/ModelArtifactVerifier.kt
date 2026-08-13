package com.dot.gallery.feature_node.depthphoto.pipeline

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Immutable provenance expected for a model file before it becomes app-visible. */
data class ModelArtifactSpec(
    val fileName: String,
    val byteSize: Long,
    val sha256: String,
    val sourceRevision: String,
) {
    init {
        require(fileName.isNotBlank() && File(fileName).name == fileName) { "Model file name must not contain a path." }
        require(byteSize > 0)
        require(sha256.matches(Regex("[0-9a-f]{64}"))) { "SHA-256 must be lowercase hexadecimal." }
        require(sourceRevision.matches(Regex("[0-9a-f]{40}"))) { "Source revision must be an immutable Git SHA." }
    }
}

class ModelArtifactVerificationException(message: String) : IOException(message)

/** Hashes candidate files and atomically publishes only a verified artifact. */
object ModelArtifactVerifier {
    private val verifiedInstalledArtifacts = mutableSetOf<String>()

    fun verify(file: File, spec: ModelArtifactSpec) {
        if (!file.isFile) throw ModelArtifactVerificationException("Model artifact is missing: ${file.name}")
        if (file.length() != spec.byteSize) {
            throw ModelArtifactVerificationException("Unexpected model size for ${spec.fileName}: ${file.length()}")
        }
        val actualHash = sha256(file)
        if (actualHash != spec.sha256) {
            throw ModelArtifactVerificationException("SHA-256 mismatch for ${spec.fileName}")
        }
    }

    /** A model atomically installed into app-private storage is immutable for this process. */
    @Synchronized fun verifyInstalledOnce(file: File, spec: ModelArtifactSpec) {
        val key = "${file.canonicalPath}:${file.length()}:${file.lastModified()}:${spec.sha256}"
        if (key !in verifiedInstalledArtifacts) {
            verify(file, spec)
            verifiedInstalledArtifacts += key
        }
    }

    /**
     * Copies a previously downloaded candidate into the destination directory only after validation.
     * A platform without atomic rename is rejected rather than publishing a partially moved artifact.
     */
    fun installAtomically(candidate: File, destinationDirectory: File, spec: ModelArtifactSpec): File {
        verify(candidate, spec)
        require(destinationDirectory.exists() || destinationDirectory.mkdirs()) { "Unable to create model directory." }
        val destination = File(destinationDirectory, spec.fileName)
        val temporary = File(destinationDirectory, ".${spec.fileName}.installing")
        try {
            candidate.inputStream().use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            verify(temporary, spec)
            try {
                Files.move(
                    temporary.toPath(),
                    destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (exception: AtomicMoveNotSupportedException) {
                throw ModelArtifactVerificationException("Atomic model installation is unavailable for ${destinationDirectory.path}.")
            }
            return destination
        } finally {
            temporary.delete()
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private const val DEFAULT_BUFFER_BYTES = 64 * 1024
}
