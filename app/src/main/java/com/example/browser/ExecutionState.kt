package com.example.browser

enum class ExecutionStatus {
  Loading,
  Ready,
  Running,
  Success,
  Error,
}

sealed interface ExecutionState {
  val status: ExecutionStatus

  data object Loading : ExecutionState {
    override val status: ExecutionStatus = ExecutionStatus.Loading
  }

  data object Ready : ExecutionState {
    override val status: ExecutionStatus = ExecutionStatus.Ready
  }

  data object Running : ExecutionState {
    override val status: ExecutionStatus = ExecutionStatus.Running
  }

  data class Success(
    val pageTitle: String,
    val testCode: String,
  ) : ExecutionState {
    override val status: ExecutionStatus = ExecutionStatus.Success
  }

  data class Error(
    val message: String,
  ) : ExecutionState {
    override val status: ExecutionStatus = ExecutionStatus.Error
  }
}
