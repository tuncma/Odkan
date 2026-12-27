package com.odkan.android.agent.runtime.privileged

enum class ExecutionType {
    SHIZUKU_BINDER,
    ROOT_SU,
    ADB_TCP,
    NONE
}

data class ExecutionResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val isSuccess: Boolean = (exitCode == 0)
)

interface PrivilegedExecutionProvider {
    fun isAvailable(): Boolean
    fun getExecutionType(): ExecutionType
    fun execute(command: String): ExecutionResult
}
