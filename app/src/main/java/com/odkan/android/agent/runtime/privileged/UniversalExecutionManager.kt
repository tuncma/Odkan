package com.odkan.android.agent.runtime.privileged

class UniversalExecutionManager(
    private val shizukuProvider: PrivilegedExecutionProvider = ShizukuExecutionProvider()
) {

    fun getActiveProvider(): PrivilegedExecutionProvider {
        return when {
            shizukuProvider.isAvailable() -> shizukuProvider
            else -> object : PrivilegedExecutionProvider {
                override fun isAvailable(): Boolean = false
                override fun getExecutionType(): ExecutionType = ExecutionType.NONE
                override fun execute(command: String): ExecutionResult {
                    return ExecutionResult(-1, "", "No privileged provider (Shizuku) available.")
                }
            }
        }
    }

    fun isPrivilegedAvailable(): Boolean = getActiveProvider().isAvailable()

    fun runPrivileged(command: String): ExecutionResult {
        return getActiveProvider().execute(command)
    }
}
