package com.anpaiss.boschdata

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.ActiveRidePage
import io.hammerhead.karooext.models.BatteryStatus
import io.hammerhead.karooext.models.ConnectionStatus
import io.hammerhead.karooext.models.DataPoint
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.DeveloperField
import io.hammerhead.karooext.models.Device
import io.hammerhead.karooext.models.DeviceEvent
import io.hammerhead.karooext.models.FieldValue
import io.hammerhead.karooext.models.FitEffect
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.ManufacturerInfo
import io.hammerhead.karooext.models.OnBatteryStatus
import io.hammerhead.karooext.models.OnConnectionStatus
import io.hammerhead.karooext.models.OnDataPoint
import io.hammerhead.karooext.models.UserProfile
import io.hammerhead.karooext.models.OnManufacturerInfo
import io.hammerhead.karooext.models.ReleaseBluetooth
import io.hammerhead.karooext.models.RequestBluetooth
import io.hammerhead.karooext.models.WriteToRecordMesg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * BoschData: the Bosch Smart System e-bike on the Karoo, over the Bosch Live
 * Data Interface (LDI V1.0, May 2026). Two ways to the bike, chosen in the
 * app: through the BEStie board, the accessory the bike stays bonded with,
 * read by the Karoo as a central ([BestieLink], the default); or directly,
 * the Karoo itself as the LDI accessory ([LdiLink], which Android's address
 * rotation breaks at every restart). What the bike sends ([LiveData]) becomes:
 *
 *  - eight data fields ([BikeFieldDataType]): battery, rider power, speed,
 *    cadence, odometer, light, the BEStie board's own battery, and BIKE LINK
 *    (the state of the link, a tap opens [LinkHelpActivity]). Their streams carry the number: boschRange
 *    reads the battery from `TYPE_EXT::bosch-data::bike_battery`;
 *  - a Karoo sensor "Bosch eBike" ([startScan]/[connectDevice]) with power
 *    (the torque sensor), optionally cadence and speed: paired once from the
 *    Karoo sensors menu, the values go in the FIT file like any sensor;
 *  - the battery % in the FIT file of every ride ([startFit]), a developer
 *    field `bosch_battery`: the discharge curve of every ride, point by point.
 */
class BoschDataExtension : KarooExtension("bosch-data", BuildConfig.VERSION_NAME) {

    private lateinit var logger: BoschDataLogger
    private lateinit var prefs: Prefs
    private var ldi: LdiLink? = null
    private var bestie: BestieLink? = null
    private var karooSystem: KarooSystemService? = null
    private val consumerIds = mutableListOf<String>()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val bikeState = MutableStateFlow(BikeState())
    private val visibleDataTypeIds = MutableStateFlow<Set<String>?>(null)

    companion object {
        @Volatile var instance: BoschDataExtension? = null
        val BLUETOOTH_PERMISSIONS = arrayOf("android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_ADVERTISE", "android.permission.BLUETOOTH_SCAN")
        const val DEVICE_UID = "bike"
        private const val SENSOR_PERIOD_MS = 1_000L     // "typical sensors emit at 1 Hz, even if the value is unchanged"
        private const val FIT_PERIOD_MS    = 5_000L
        /** FIT base type UINT8 = 2 (Garmin FIT SDK). Field 0 of this extension. */
        private val FIT_BATTERY = DeveloperField(fieldDefinitionNumber = 0, fitBaseTypeId = 2, fieldName = "bosch_battery", units = "%")
        private const val BT_RESOURCE = "bosch-data-link"
    }

    override val types: List<DataTypeImpl> by lazy { listOf(
        BikeFieldDataType(extension, "bike_battery", BikeFieldDataType.Kind.BATTERY, bikeState, visibleDataTypeIds),
        BikeFieldDataType(extension, "bike_power", BikeFieldDataType.Kind.POWER, bikeState, visibleDataTypeIds),
        BikeFieldDataType(extension, "bike_speed", BikeFieldDataType.Kind.SPEED, bikeState, visibleDataTypeIds),
        BikeFieldDataType(extension, "bike_cadence", BikeFieldDataType.Kind.CADENCE, bikeState, visibleDataTypeIds),
        BikeFieldDataType(extension, "bike_odometer", BikeFieldDataType.Kind.ODOMETER, bikeState, visibleDataTypeIds),
        BikeFieldDataType(extension, "bike_light", BikeFieldDataType.Kind.LIGHT, bikeState, visibleDataTypeIds),
        BikeFieldDataType(extension, "board_battery", BikeFieldDataType.Kind.BOARD_BATTERY, bikeState, visibleDataTypeIds),
        BikeFieldDataType(extension, "bike_link", BikeFieldDataType.Kind.LINK, bikeState, visibleDataTypeIds),
    ) }

    /** The "Bluetooth off" alert, once per ride (reset at every FIT start). */
    @Volatile private var btAlertShown = false

    // Android Bluetooth on/off: on a Karoo with no Bluetooth LE device paired, Hammerhead's sensor
    // service switches it off at START (issue #1). The field says so and the rider gets one alert.
    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> bikeState.update { it.copy(btOn = true) }
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    val s = bikeState.value
                    bikeState.update { if (it.btOn) it.copy(btOn = false) else it }
                    if (s.recording && s.enabled && !btAlertShown) {
                        btAlertShown = true
                        logger.log("SYS  ", "Bluetooth spento a registrazione in corso: avviso al ciclista")
                        showBluetoothOffAlert()
                    }
                }
            }
        }
    }

    @Volatile private var subscribed = false

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.anpaiss.karoopanels.PanelNight.set(newConfig)
    }

    override fun onCreate() {
        super.onCreate()
        com.anpaiss.karoopanels.PanelNight.set(resources.configuration)   // the panels follow the Karoo's day and night
        logger = BoschDataLogger(applicationContext)
        BoschDataLogger.shared = logger
        prefs = Prefs(applicationContext)
        instance = this
        runCatching {
            val pi = packageManager.getPackageInfo(packageName, 0)
            logger.log("SYS  ", "Versione ${pi.versionName} (${pi.longVersionCode}); fonte ${if (prefs.viaBoard) "scheda BEStie" else "bici diretta"}; sensore: potenza ${prefs.sensorPower}, cadenza ${prefs.sensorCadence}, velocità ${prefs.sensorSpeed}; FIT batteria ${prefs.fitBattery}")
        }
        ldi = LdiLink(applicationContext, logger, prefs, ldiListener)
        bestie = BestieLink(applicationContext, logger, prefs, ldiListener)
        bikeState.update { it.copy(enabled = prefs.enabled, permission = bluetoothGranted(), viaBoard = prefs.viaBoard,
            btOn = getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true) }
        registerReceiver(btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        if (prefs.enabled) startBikeLink()
        karooSystem = KarooSystemService(applicationContext).also { ks ->
            ks.connect { connected ->
                if (connected) holdBluetooth(prefs.enabled)
                // karoo-ext registers the consumers again by itself after a reconnect: add them once
                if (!connected || subscribed) return@connect
                subscribed = true
                consumerIds += ks.addConsumer(ActiveRidePage.Params, { _ -> }, {}) { ev: ActiveRidePage ->
                    visibleDataTypeIds.value = ev.page.elements.map { it.dataTypeId }.toSet()
                }
                // Miles and mph for the riders who chose them on the Karoo, live
                consumerIds += ks.addConsumer { p: UserProfile ->
                    val imperial = p.preferredUnit.distance == UserProfile.PreferredUnit.UnitType.IMPERIAL
                    if (imperial != bikeState.value.imperial) bikeState.update { it.copy(imperial = imperial) }
                }
            }
        }
    }

    // ── Bike link ─────────────────────────────────────────────────────────

    private val ldiListener = object : LdiLink.Listener {
        override fun onLiveData(data: LiveData) {
            // compare-and-set: the other threads' changes (Bluetooth, profile, recording) are never lost (Gemini 14.A.3)
            var before: BikeState
            var after: BikeState
            do { before = bikeState.value; after = before.merge(data, System.currentTimeMillis()) } while (!bikeState.compareAndSet(before, after))
            // Every change of the displayed % in the log, with where the bike is: the discharge curve is readable from here too
            if (data.socPct != null && data.socPct != before.socPct)
                logger.log("BIKE ", "Batteria ${before.socPct?.let { "$it → " } ?: ""}${data.socPct} %" +
                    (after.odometerM?.let { ", odometro %.1f km".format(it / 1000.0) } ?: "") +
                    (if (after.chargerConnected == true) ", in carica" else ""))
            if (data.chargerConnected != null && data.chargerConnected != before.chargerConnected)
                logger.log("BIKE ", if (data.chargerConnected) "Caricabatterie collegato" else "Caricabatterie scollegato")
            if (data.lightOn != null && data.lightOn != before.lightOn) logger.log("BIKE ", "Luce ${if (data.lightOn) "accesa" else "spenta"}")
        }
        override fun onBoard(battPct: Int?) {
            bikeState.update { s -> if (battPct != s.boardBattPct) s.copy(boardBattPct = battPct, boardLastPct = battPct ?: s.boardLastPct) else s }
        }
        override fun onBoardLink(linked: Boolean) {
            bikeState.update { it.copy(boardLinked = linked) }
        }
        override fun onLinkChanged(connected: Boolean) {
            bikeState.update { it.copy(connected = connected) }
            logger.log("BIKE ", if (connected) "Bici collegata: dati in arrivo" else "Bici scollegata: campi su --, sensore in ricerca")
        }
    }

    fun bluetoothGranted(): Boolean = Build.VERSION.SDK_INT < 31 ||
        BLUETOOTH_PERMISSIONS.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun startBikeLink() {
        bikeState.update { it.copy(permission = bluetoothGranted()) }
        if (!bluetoothGranted()) { logger.log("LDI  ", "Permessi Bluetooth assenti: collegamento alla bici non avviato (concederli nell'app)"); return }
        if (prefs.viaBoard) runCatching { bestie?.start() }.onFailure { logger.logError("BEST ", "Avvio del client verso la scheda fallito", it) }
        else runCatching { ldi?.start() }.onFailure { logger.logError("LDI  ", "Avvio del collegamento alla bici fallito", it) }
    }

    private fun stopBikeLink() {
        bestie?.stop(); ldi?.stop()
        bikeState.update { it.copy(connected = false, boardBattPct = null, boardLinked = false) }
    }

    /** The ON/OFF switch of the app and the Bluetooth permissions: the link follows them. */
    fun onEnabledChanged(on: Boolean) {
        bikeState.update { it.copy(enabled = on, permission = bluetoothGranted()) }
        if (on) startBikeLink() else stopBikeLink()
        holdBluetooth(on)
    }

    /**
     * The Karoo's sensor service switches Bluetooth off at START when no Bluetooth LE sensor is paired (issue #1).
     * RequestBluetooth asks the Karoo to keep it on for us (Hammerhead's answer to issue #2): held while the
     * link is on, released when it is switched off or the extension stops.
     */
    private var btHeld = false
    private fun holdBluetooth(on: Boolean) {
        val ks = karooSystem?.takeIf { it.connected } ?: return
        if (on == btHeld) return
        btHeld = on
        ks.dispatch(if (on) RequestBluetooth(BT_RESOURCE) else ReleaseBluetooth(BT_RESOURCE))
        logger.log("SYS  ", if (on) "Bluetooth chiesto al Karoo (RequestBluetooth)" else "Bluetooth rilasciato al Karoo (ReleaseBluetooth)")
    }

    /** The source switch in the app: stop one link, start the other. */
    fun onSourceChanged(viaBoard: Boolean) {
        prefs.viaBoard = viaBoard
        bikeState.update { it.copy(viaBoard = viaBoard) }
        logger.log("SYS  ", "Fonte dei dati: ${if (viaBoard) "scheda BEStie" else "bici diretta"}")
        stopBikeLink()
        if (prefs.enabled) startBikeLink()
    }

    /** The PAIR BIKE button (direct link): start the pairing from scratch. */
    fun pairBike() {
        bikeState.update { it.cleared() }
        ldi?.forgetBike()
    }

    /** The FORGET BOARD button (board link): look for any BEStie again. */
    fun forgetBoard() {
        bikeState.update { it.cleared() }
        bestie?.forgetBoard()
    }

    // ── BIKE LINK: help popup and alert ───────────────────────────────────

    fun currentState(): BikeState = bikeState.value

    /** SEARCH AGAIN in the popup. */
    fun searchAgain() { bestie?.searchAgain() }

    /** TURN BLUETOOTH ON in the popup: once, only when the rider asks (never automatically, to avoid a tug of war with the Karoo). */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun turnBluetoothOn(): Boolean {
        val ok = runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.enable() == true }
            .onFailure { logger.logError("SYS  ", "Accensione del Bluetooth fallita", it) }.getOrDefault(false)
        logger.log("SYS  ", "TURN BLUETOOTH ON dal campo BIKE LINK: ${if (ok) "richiesta accettata" else "rifiutata"}")
        return ok
    }

    /** TEST POPUP in the app, and the real alert when Bluetooth goes off during a ride. */
    fun showBluetoothOffAlert() {
        karooSystem?.dispatch(InRideAlert("bosch-data-bt-off", R.drawable.ic_launcher,
            getString(R.string.alert_bt_off_title), getString(R.string.alert_bt_off_text), 15_000L,
            R.color.field_bad, R.color.field_text))
    }

    /** For the app screen. */
    fun bikeSummary(): String {
        val s = bikeState.value
        val link = if (prefs.viaBoard) bestie?.status() else ldi?.status()
        return when {
            !prefs.enabled -> "off"
            !bluetoothGranted() -> "Bluetooth permission MISSING: grant it below"
            link == null -> "extension not running"
            s.connected -> link + (s.socPct?.let { ", battery $it %" } ?: "") + (s.odometerM?.let {
                if (s.imperial) ", odometer %.1f mi".format(it / BikeFieldDataType.M_PER_MI) else ", odometer %.1f km".format(it / 1000.0) } ?: "")
            else -> link + (if (s.updatedMs > 0L) ", last data ${(System.currentTimeMillis() - s.updatedMs) / 60_000} min ago" else "")
        }
    }

    // ── The bike as a Karoo sensor ────────────────────────────────────────

    private fun sensorTypes(): List<String> = listOfNotNull(
        if (prefs.sensorPower) DataType.Source.POWER else null,
        if (prefs.sensorCadence) DataType.Source.CADENCE else null,
        if (prefs.sensorSpeed) DataType.Source.SPEED else null)

    override fun startScan(emitter: Emitter<Device>) {
        val types = sensorTypes()
        logger.log("SENS ", "Ricerca sensori del Karoo: offro 'Bosch eBike' con $types")
        if (types.isNotEmpty()) emitter.onNext(Device(extension, DEVICE_UID, types, "Bosch eBike"))
    }

    override fun connectDevice(uid: String, emitter: Emitter<DeviceEvent>) {
        if (uid != DEVICE_UID) return
        logger.log("SENS ", "Sensore 'Bosch eBike' collegato dal Karoo")
        var points = 0L
        val job = scope.launch {
            emitter.onNext(OnManufacturerInfo(ManufacturerInfo(manufacturer = "Bosch", modelNumber = "Smart System")))
            var lastConnected: Boolean? = null
            var lastSoc = -1
            while (true) {
                val s = bikeState.value
                if (s.connected != lastConnected) {
                    lastConnected = s.connected
                    logger.log("SENS ", "Sensore: ${if (s.connected) "CONNECTED" else "SEARCHING"} ($points punti finora)")
                    emitter.onNext(OnConnectionStatus(if (s.connected) ConnectionStatus.CONNECTED else ConnectionStatus.SEARCHING))
                }
                if (s.connected) points++
                s.socPct?.let { if (it != lastSoc) { lastSoc = it; emitter.onNext(OnBatteryStatus(BatteryStatus.fromPercentage(it))) } }
                if (s.connected) {
                    if (prefs.sensorPower) s.riderPowerW?.let {
                        emitter.onNext(OnDataPoint(DataPoint(DataType.Source.POWER, mapOf(DataType.Field.POWER to it.toDouble())))) }
                    if (prefs.sensorCadence) s.cadenceRpm?.let {
                        emitter.onNext(OnDataPoint(DataPoint(DataType.Source.CADENCE, mapOf(DataType.Field.CADENCE to it.toDouble())))) }
                    if (prefs.sensorSpeed) s.speedKmh?.let {
                        emitter.onNext(OnDataPoint(DataPoint(DataType.Source.SPEED, mapOf(DataType.Field.SPEED to it / 3.6)))) }
                }
                delay(SENSOR_PERIOD_MS)
            }
        }
        emitter.setCancellable { job.cancel(); logger.log("SENS ", "Sensore 'Bosch eBike' scollegato dal Karoo dopo $points punti") }
    }

    // ── The battery in the FIT file ───────────────────────────────────────

    override fun startFit(emitter: Emitter<FitEffect>) {
        logger.log("FIT  ", "Scrittura FIT avviata: campo bosch_battery ogni ${FIT_PERIOD_MS / 1000} s con la bici collegata")
        btAlertShown = false
        bikeState.update { it.copy(recording = true) }
        var records = 0L
        val job = scope.launch {
            while (true) {
                val s = bikeState.value
                if (prefs.fitBattery && s.connected) s.socPct?.let {
                    emitter.onNext(WriteToRecordMesg(listOf(FieldValue(0, it.toDouble(), FIT_BATTERY))))
                    records++
                    if (records == 1L) logger.log("FIT  ", "Primo valore scritto nel FIT: $it %")
                }
                delay(FIT_PERIOD_MS)
            }
        }
        emitter.setCancellable {
            job.cancel()
            bikeState.update { it.copy(recording = false) }
            logger.log("FIT  ", "Scrittura FIT fermata dopo $records valori")
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(btReceiver) }
        holdBluetooth(false)
        consumerIds.forEach { id -> karooSystem?.removeConsumer(id) }
        karooSystem?.disconnect()
        bestie?.stop()
        ldi?.stop()
        scope.cancel()
        instance = null
        logger.log("SYS  ", "Estensione fermata")
        super.onDestroy()
    }
}
