package io.github.bropines.birdsocks.appfunctions

import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionException
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceDelegate
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.internal.AppFunctionInventory
import androidx.appfunctions.internal.NullTranslatorSelector
import androidx.appfunctions.internal.`$AggregatedAppFunctionInventory_Impl`
import androidx.appfunctions.internal.`$AggregatedAppFunctionInvoker_Impl`
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.function.Consumer

/**
 * Bridges Android 16+ system AppFunction execution requests to the
 * KSP-generated invoker and inventory. Constructs the aggregated classes
 * directly so R8 cannot strip reflection lookups, and runs invocations on
 * [Dispatchers.IO] because functions call the NetBird daemon bridge.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class BirdSocksAppFunctionService : AppFunctionService() {

    private val inventory = `$AggregatedAppFunctionInventory_Impl`()
    private lateinit var delegate: AppFunctionServiceDelegate
    private lateinit var scope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        delegate = AppFunctionServiceDelegate(
            this,
            Dispatchers.IO,
            inventory,
            `$AggregatedAppFunctionInvoker_Impl`(),
            NullTranslatorSelector(),
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onExecuteFunction(
        request: ExecuteAppFunctionRequest,
        cancellationSignal: CancellationSignal,
        callback: Consumer<ExecuteAppFunctionResponse>,
    ) {
        val job = scope.launch {
            callback.accept(executeFunction(request))
        }
        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    private suspend fun executeFunction(request: ExecuteAppFunctionRequest): ExecuteAppFunctionResponse =
        try {
            delegate.executeFunction(request)
        } catch (e: AppFunctionException) {
            ExecuteAppFunctionResponse.Error(e)
        } catch (e: Exception) {
            ExecuteAppFunctionResponse.Error(AppFunctionAppUnknownException(e.message))
        }

    override fun resolveInventory(): AppFunctionInventory? = inventory
}
