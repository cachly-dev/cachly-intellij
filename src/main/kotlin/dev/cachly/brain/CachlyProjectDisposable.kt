package dev.cachly.brain

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project

/**
 * Lightweight project-scoped [Disposable] used as parent for MessageBus connections
 * and listeners so they are automatically disconnected on project close or plugin unload.
 */
@Service(Service.Level.PROJECT)
class CachlyProjectDisposable : Disposable {

    override fun dispose() {
        // IntelliJ Disposer automatically disposes all registered children.
    }

    companion object {
        fun getInstance(project: Project): CachlyProjectDisposable =
            project.getService(CachlyProjectDisposable::class.java)
    }
}
