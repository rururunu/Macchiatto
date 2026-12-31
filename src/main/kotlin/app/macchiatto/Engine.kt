package app.macchiatto

import java.util.concurrent.CompletableFuture



/** Delivers incoming messages to the bounded History. No Compose dependency. */
internal interface MqttEngineAdapter : AutoCloseable {
    val state: String
    val error: String get() = ""
    val meanAck: Double
    fun count(filter: String): Long
    fun connect(profile: Broker.Profile, password: String)
    fun change(filter: String, qos: Int?, previous: String? = null, previousQos: Int? = null, done: (String?) -> Unit)
    fun send(topic: String, payload: ByteArray, qos: Int, retain: Boolean): CompletableFuture<Void>
}

internal class MacchiattoAdapter(private val history: History) : MqttEngineAdapter {
    private var client: Broker? = null
    override val state get() = when (client?.state()?.substringBefore(" ·")) {
        "Connected" -> "online"
        "Connecting…" -> "connecting"
        "Retrying" -> "retry"
        "Failed" -> "failed"
        else -> "offline"
    }
    override val error get() = client?.problem.orEmpty()
    override val meanAck get() = client?.meanAckMillis() ?: -1.0
    override fun count(filter: String) = client?.count(filter) ?: 0L
    override fun connect(profile: Broker.Profile, password: String) {
        close()
        client = Broker(history).also { it.open(profile,password) }
    }
    override fun change(filter: String, qos: Int?, previous: String?, previousQos: Int?, done: (String?) -> Unit) {
        val c = client
        if (c == null) done(null) else c.change(filter, qos, previous, previousQos, done)
    }
    override fun send(topic: String, payload: ByteArray, qos: Int, retain: Boolean) =
        requireNotNull(client).publish(topic,payload,qos,retain)
    override fun close() { client?.close(); client = null }
}
