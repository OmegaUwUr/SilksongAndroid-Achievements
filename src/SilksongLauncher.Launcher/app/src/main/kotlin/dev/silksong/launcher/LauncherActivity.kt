// LauncherActivity — the menu, and the app's entry point once the game has
// been built. GameActivity is a regular non-launchable Activity, invoked only
// via the Intent in launchGame().
//
// One panel: a button stack (Log in, Pull saves, Push saves, Settings, Launch
// game) beside a live mirror of LauncherLog, so the user can see what is
// happening end to end. Sign-in state is persisted via TokenStore and GogAuth; see CloudAccount.

package dev.silksong.launcher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class LauncherActivity : Activity() {

    companion object {
        /** Set by setup only when the app was just opened from its icon. */
        const val EXTRA_AUTO_LAUNCH = "dev.silksong.launcher.extra.AUTO_LAUNCH"

        // The game is the depot-built player in this same package. It is not
        // Unity's own activity: dev.silksong.shell.GameActivity owns the
        // window and points the engine's library lookup at app storage.
        private const val UNITY_ACTIVITY_CLASS = "dev.silksong.shell.GameActivity"

        private const val REQ_LOGIN = 1
        private const val REQ_GOG_LOGIN = 2
        private const val REQ_STEAM_ACCOUNT = 3
    }

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Panels.
    private lateinit var launchPanel: LinearLayout

    // Launch-panel widgets.
    private lateinit var txtLoginStatus: TextView
    private lateinit var btnLogin: Button
    private lateinit var btnPull: Button
    private lateinit var btnPush: Button
    private lateinit var spinPull: ProgressBar
    private lateinit var spinPush: ProgressBar
    private lateinit var btnMods: Button
    private lateinit var btnSettings: Button
    private lateinit var btnAchievements: AchievementPreviewView
    private lateinit var btnLaunch: Button

    /**
     * One player-class repair per visit to this screen. See
     * [repairPlayerClasses].
     */
    private var repairAttempted = false
    private lateinit var logScroll: ScrollView
    private lateinit var txtLog: TextView

    private lateinit var settings: SettingsStore

    /** Steam or GOG, whichever cloud saves sync with -- one at a time. See [CloudAccount]. */
    private var account: CloudAccount? = null

    // True between launchGame() and the next onResume. Drives the
    // auto-push trigger: only push when we just returned from the game
    // (so a casual "user opened the launcher to read the log" doesn't
    // fire a push).
    private var returningFromGame: Boolean = false

    // Reentrancy guard for cloud operations — manual + auto can both
    // schedule pulls/pushes and we don't want overlapping sessions on
    // the same Steam account.
    private var cloudJob: Job? = null

    // The readiness sequence is separate from ordinary cloud jobs because it
    // also waits for the achievement service and prepares local game data.
    private var launchJob: Job? = null

    // Mirrors LauncherLog into the on-screen log panel.
    private val logListener = LauncherLog.Listener { _, snapshot ->
        runOnUiThread {
            txtLog.text = snapshot.joinToString("\n")
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_launcher)

        launchPanel = findViewById(R.id.launch_panel)
        txtLoginStatus = findViewById(R.id.txt_login_status)
        btnLogin = findViewById(R.id.btn_login)
        btnPull = findViewById(R.id.btn_pull)
        btnPush = findViewById(R.id.btn_push)
        spinPull = findViewById(R.id.spin_pull)
        spinPush = findViewById(R.id.spin_push)
        btnMods = findViewById(R.id.btn_mods)
        btnSettings = findViewById(R.id.btn_settings)
        btnAchievements = findViewById(R.id.btn_logs)
        btnLaunch = findViewById(R.id.btn_launch)
        logScroll = findViewById(R.id.log_scroll)
        txtLog = findViewById(R.id.txt_log)

        // Seed log mirror with any messages emitted before we attached.
        txtLog.text = LauncherLog.snapshot().joinToString("\n")
        LauncherLog.addListener(logListener)

        settings = SettingsStore(this)
        account = CloudAccount.current(this)
        refreshLoginUi()
        LauncherLog.log("Launcher ready. Signed in: ${account?.label ?: "no"}")

        // Attach click listeners up front — independent of which panel
        // is visible. setOnClickListener registers on the View object
        // itself; visibility transitions don't unregister anything.
        // Doing it here (vs deferring into showLaunchPanel's post()) is
        // important because the Ayn Thor's built-in gamepad input puts
        // Android into "non-touch focus mode": tap-1 just moves focus,
        // tap-2 fires the click — which was the actual two-press bug.
        // Setting listeners early + NEVER calling requestFocus() keeps
        // the activity in touch mode where tap = click.
        btnLogin.setOnClickListener { onLoginClicked() }
        btnPull.setOnClickListener { onPullClicked() }
        btnPush.setOnClickListener { onPushClicked() }
        btnMods.setOnClickListener {
            startActivity(Intent(this, ModsActivity::class.java))
        }
        btnSettings.setOnClickListener { onSettingsClicked() }
        btnAchievements.setOnClickListener {
            startActivity(Intent(this, AchievementViewerActivity::class.java))
        }
        btnLaunch.setOnClickListener { onLaunchClicked() }

        showLaunchPanel()

        // Only a genuine app open: setup forwarding the icon tap (or the icon
        // landing here directly). Not a recreation behind the game, and not a
        // hand-off after a build or a "Play" tap on the setup screen.
        val opened = intent?.getBooleanExtra(EXTRA_AUTO_LAUNCH, false) == true ||
            intent?.action == Intent.ACTION_MAIN
        if (savedInstanceState == null && opened && settings.autoLaunch) {
            LauncherLog.log("Auto-launch: starting the game")
            btnLaunch.post { onLaunchClicked() }
        }
    }

    override fun onDestroy() {
        LauncherLog.removeListener(logListener)
        uiScope.cancel()
        super.onDestroy()
    }

    // ── State transitions ──────────────────────────────────────────────

    private fun showLaunchPanel() {
        launchPanel.visibility = View.VISIBLE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private val profileListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { refreshLoginUi() }
    }

    override fun onResume() {
        super.onResume()
        SteamProfile.prefs(this).registerOnSharedPreferenceChangeListener(profileListener)
        // A sign-in can change on another screen -- setup's GOG download
        // signs in to GOG, and with it out of Steam.
        account = CloudAccount.current(this)
        refreshLoginUi()
        btnAchievements.start()
        if (intent.getBooleanExtra("manual_achievement_check", false)) {
            intent.removeExtra("manual_achievement_check")
            onLaunchClicked(manualAchievementCheck = true)
        }
        // Auto-push fires after the user returns from playing the
        // game. We use a flag (set in launchGame) instead of just
        // "always on resume" so dismissing dialogs / opening
        // Settings + coming back doesn't trigger a push.
        if (returningFromGame) {
            returningFromGame = false
            maybeAutoPush()
        }
    }

    // ── Login ──────────────────────────────────────────────────────────

    override fun onPause() {
        SteamProfile.prefs(this).unregisterOnSharedPreferenceChangeListener(profileListener)
        btnAchievements.stop()
        super.onPause()
    }

    /**
     * Signed out, this asks which service to sign in to. Signed in to Steam it
     * opens the account page, which has the visibility choice and sign-out;
     * GOG has no such page, so there it offers to sign out directly. There is
     * no switching straight from one to the other -- signing out and picking
     * the other is the way, and says plainly that the first is gone.
     */
    private fun onLoginClicked() {
        when (val current = account) {
            is CloudAccount.Steam -> {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(this, SteamAccountActivity::class.java), REQ_STEAM_ACCOUNT)
                return
            }
            CloudAccount.Gog -> {
                confirmSignOut(current)
                return
            }
            null -> Unit
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.sign_in_pick_title)
            .setItems(arrayOf("Steam", "GOG")) { _, which ->
                val activity = if (which == 0) LoginActivity::class.java else GogLoginActivity::class.java
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(this, activity), if (which == 0) REQ_LOGIN else REQ_GOG_LOGIN)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmSignOut(current: CloudAccount) {
        android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.sign_out_title, current.label))
            .setMessage(R.string.sign_out_message)
            .setPositiveButton(R.string.sign_out_confirm) { _, _ ->
                CloudAccount.signOut(this, current)
                account = null
                refreshLoginUi()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    @Deprecated("Use the Activity Result APIs — fine for Phase 1 scaffolding")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_GOG_LOGIN) {
            onGogLogin(resultCode, data)
            return
        }
        if (requestCode == REQ_STEAM_ACCOUNT) {
            // RESULT_OK from the account page means "sign out".
            if (resultCode == RESULT_OK) {
                cloudJob?.cancel()
                launchJob?.cancel()
                // Not CloudAccount.signOut: stopSafely sends any unlock still
                // pending before it lets the session go.
                AchievementService.stopSafely(this)
                TokenStore(this).clear()
                LauncherLog.log("Signed out of Steam")
            }
            account = CloudAccount.current(this)
            refreshLoginUi()
            return
        }
        if (requestCode != REQ_LOGIN) return
        if (resultCode != RESULT_OK || data == null) {
            LauncherLog.log("Login cancelled")
            return
        }
        val accountName = data.getStringExtra(LoginActivity.EXTRA_ACCOUNT)
        val token = data.getStringExtra(LoginActivity.EXTRA_TOKEN)
        if (accountName.isNullOrEmpty() || token.isNullOrEmpty()) {
            LauncherLog.log("Login returned without account/token")
            return
        }
        val newCreds = TokenStore.Credentials(accountName, token)
        CloudAccount.signedInToSteam(this, newCreds)
        account = CloudAccount.Steam(newCreds)
        refreshLoginUi()
    }

    private fun onGogLogin(resultCode: Int, data: Intent?) {
        val code = data?.getStringExtra(GogLoginActivity.EXTRA_CODE)
        if (resultCode != RESULT_OK || code.isNullOrEmpty()) {
            LauncherLog.log("GOG sign-in cancelled")
            return
        }
        btnLogin.isEnabled = false
        uiScope.launch {
            try {
                GogAuth.authenticateWithCode(this@LauncherActivity, code)
                // The same question the Steam sign-in asks: a signed-in account
                // is what LaunchReadiness takes as leave to play.
                if (GogApi.owns(this@LauncherActivity, GogInstaller.PRODUCT_ID)) {
                    CloudAccount.signedInToGog(this@LauncherActivity)
                    account = CloudAccount.Gog
                } else {
                    GogAuth.signOut(this@LauncherActivity)
                    LauncherLog.log("GOG sign-in refused: the account does not own Silksong")
                    gogSignInFailed(getString(R.string.gog_not_owned))
                }
            } catch (t: kotlinx.coroutines.CancellationException) {
                throw t
            } catch (t: Throwable) {
                GogAuth.signOut(this@LauncherActivity)
                LauncherLog.log("GOG sign-in failed: ${t.message ?: t.javaClass.simpleName}")
                gogSignInFailed(getString(R.string.gog_sign_in_failed, t.message ?: t.javaClass.simpleName))
            } finally {
                btnLogin.isEnabled = true
                refreshLoginUi()
            }
        }
    }

    private fun gogSignInFailed(why: String) {
        if (isFinishing || isDestroyed) return
        android.app.AlertDialog.Builder(this)
            .setMessage(why)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun refreshLoginUi() {
        val a = account
        if (a == null) {
            txtLoginStatus.setText(R.string.steam_dashboard_signed_out)
            txtLoginStatus.setTextColor(getColor(R.color.text_muted))
            btnLogin.text = getString(R.string.action_sign_in)
            btnPull.isEnabled = false
            btnPush.isEnabled = false
        } else {
            // Steam's public persona name, never the sign-in name; GOG's
            // sign-in carries no name to show.
            txtLoginStatus.text = when (a) {
                is CloudAccount.Steam ->
                    getString(R.string.steam_public_signed_in, SteamProfile.name(this, a.credentials.accountName))
                CloudAccount.Gog -> getString(R.string.gog_dashboard_signed_in)
            }
            txtLoginStatus.setTextColor(getColor(R.color.status_green))
            btnLogin.text = getString(R.string.action_signed_into, a.label)
            btnPull.isEnabled = cloudJob?.isActive != true
            btnPush.isEnabled = cloudJob?.isActive != true
        }
    }

    // ── Cloud save: pull (Phase 1c) ────────────────────────────────────

    private fun onPullClicked() {
        val c = account
        if (c == null) {
            LauncherLog.log("Pull: not logged in")
            return
        }
        runCloudJob(spinPull, btnPull, R.string.action_pull_saves_busy) { pullFlow(c, source = "manual") }
    }

    /**
     * Shared analyze + conflict-prompt + download pipeline used by the
     * Pull button and the pre-launch sync. Either pulls EVERYTHING the
     * analyzer flagged (safe set + conflicts when the user keeps remote)
     * or pulls NOTHING — never a per-slot mix.
     *
     * Returns true if the caller may proceed (synced, nothing to do, or
     * the conflict was resolved by keeping local/remote); false if the
     * conflict was cancelled OR, on Steam, the operation itself failed.
     * The strict result matters to launch readiness: the game must not
     * start while the requested pre-launch Cloud check is incomplete.
     */
    private suspend fun pullFlow(c: CloudAccount, source: String): Boolean {
        CloudStatus.begin(this, c.statusKey, false)
        var outcome = "success"
        try {
            LauncherLog.log("Analyzing cloud vs local saves ($source pull)…")
            val analysis = CloudSync.analyzePull(this@LauncherActivity, c)

            if (analysis.toDownload.isEmpty() && analysis.conflicts.isEmpty()) {
                LauncherLog.log("Pull: nothing newer on cloud")
                return true
            }

            if (analysis.hasConflicts) {
                when (confirmConflictResolution(analysis.conflicts.map { it.localFile.name }, newerSide = "local")) {
                    ConflictChoice.KEEP_LOCAL -> {
                        LauncherLog.log("Conflict: keep local — pushing local saves over cloud")
                        pushLocalOverCloud(c)
                        return true
                    }
                    ConflictChoice.CANCEL -> {
                        outcome = "cancelled"
                        LauncherLog.log("Pull cancelled by user (local is newer for ${analysis.conflicts.size} file(s))")
                        return false
                    }
                    ConflictChoice.KEEP_REMOTE -> {
                        // Fall through: download EVERYTHING flagged (safe +
                        // conflicts), clobbering the newer local copies with
                        // cloud. All-or-nothing — never a mix of slots.
                        LauncherLog.log("Conflict: keep remote — overwriting local with cloud")
                    }
                }
                CloudSync.pullItems(this@LauncherActivity, c, analysis.toDownload + analysis.conflicts).requireCloudSuccess()
            } else {
                CloudSync.pullItems(this@LauncherActivity, c, analysis.toDownload).requireCloudSuccess()
            }
            return true
        } catch (t: Throwable) {
            outcome = if (t is kotlinx.coroutines.CancellationException) "cancelled" else "failed"
            if (t is kotlinx.coroutines.CancellationException) throw t
            LauncherLog.log("Pull failed: ${t.message ?: t.javaClass.simpleName}")
            android.util.Log.e("SilksongLauncher.Cloud", "pull flow failed ($source)", t)
            signInLost(c, t)
            // A Steam launch needs the connection anyway, so it stops here
            // rather than playing on a save that may be out of date. GOG's
            // does not, and being offline is no reason not to play.
            return c is CloudAccount.Gog
        } finally {
            CloudStatus.finish(this, c.statusKey, outcome)
        }
    }

    // ── Cloud save: push (Phase 1d) ────────────────────────────────────

    private fun onPushClicked() {
        val c = account
        if (c == null) {
            LauncherLog.log("Push: not logged in")
            return
        }
        runCloudJob(spinPush, btnPush, R.string.action_push_saves_busy) { pushFlow(c) }
    }

    /**
     * Settings → auto-push, triggered from [onResume] when we just
     * came back from the game. Same execution path as the manual
     * Push button: a conflict prompt still appears if any local
     * file is older than the cloud copy.
     */
    private fun maybeAutoPush() {
        val c = account ?: return
        if (!settings.autoPush) return
        LauncherLog.log("Auto-push: starting (returned from game, settings enabled)")
        runCloudJob(spinPush, btnPush, R.string.action_push_saves_busy) { pushFlow(c) }
    }

    private suspend fun pushFlow(c: CloudAccount) {
        CloudStatus.begin(this, c.statusKey, true)
        var outcome = "success"
        try {
            LauncherLog.log("Analyzing local vs cloud saves…")
            val analysis = CloudSync.analyzePush(this@LauncherActivity, c)

            // Proceed when there's anything to do — uploads, conflicts,
            // OR cloud orphans to prune. Without the toDelete check we
            // bail out whenever nothing is queued for upload, so a
            // "delete-only" push (local pruned a rotated userN.dat.bakM
            // backup that cloud still holds, with no newer file to send)
            // would skip pushItems/toDelete entirely and leak the orphan.
            if (analysis.toUpload.isEmpty() &&
                analysis.conflicts.isEmpty() &&
                analysis.toDelete.isEmpty()
            ) {
                LauncherLog.log("Push: nothing to do (all ${analysis.skipped.size} local file(s) already match cloud, no orphans)")
                return
            }

            if (analysis.hasConflicts) {
                when (confirmConflictResolution(analysis.conflicts.map { it.localFile.name }, newerSide = "cloud")) {
                    ConflictChoice.KEEP_REMOTE -> {
                        LauncherLog.log("Conflict: keep remote — pulling cloud saves over local")
                        pullCloudOverLocal(c)
                        return
                    }
                    ConflictChoice.CANCEL -> {
                        outcome = "cancelled"
                        LauncherLog.log("Push cancelled by user (cloud is newer for ${analysis.conflicts.size} file(s))")
                        return
                    }
                    ConflictChoice.KEEP_LOCAL -> {
                        // Fall through: upload EVERYTHING (safe + conflicts),
                        // clobbering the newer cloud copies with local.
                        LauncherLog.log("Conflict: keep local — overwriting cloud with local")
                    }
                }
                CloudSync.pushItems(this@LauncherActivity, c, analysis.all, toDelete = analysis.toDelete).requireCloudSuccess()
            } else {
                CloudSync.pushItems(this@LauncherActivity, c, analysis.toUpload, toDelete = analysis.toDelete).requireCloudSuccess()
            }
        } catch (t: Throwable) {
            outcome = if (t is kotlinx.coroutines.CancellationException) "cancelled" else "failed"
            if (t is kotlinx.coroutines.CancellationException) throw t
            LauncherLog.log("Push failed: ${t.message ?: t.javaClass.simpleName}")
            android.util.Log.e("SilksongLauncher.Cloud", "push flow failed", t)
            signInLost(c, t)
        } finally {
            CloudStatus.finish(this, c.statusKey, outcome)
        }
    }

    /**
     * When a cloud operation failed because the sign-in itself is gone --
     * Steam or GOG no longer takes the saved token -- says so, and signs out.
     *
     * Kept otherwise, a dead sign-in leaves the button reading "Signed into
     * Steam" while every sync fails the same way, with the reason only in the
     * log.
     */
    private fun signInLost(failed: CloudAccount, t: Throwable) {
        if (!CloudAccount.isSignInLost(t)) return
        // Only if it is still the account that failed: a sign-in made in the
        // meantime is not the one that expired.
        if (account != failed) return
        CloudAccount.signOut(this, failed)
        account = null
        refreshLoginUi()
        if (isFinishing || isDestroyed) return
        android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.sign_in_expired_title, failed.label))
            .setMessage(getString(R.string.sign_in_expired_message, failed.label))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private enum class ConflictChoice { KEEP_LOCAL, KEEP_REMOTE, CANCEL }

    /**
     * Conflict resolver shown when local and cloud have diverged since
     * the last sync (one side is strictly newer than the other). Offers
     * a clear three-way choice instead of an ambiguous "overwrite?":
     *
     *   Keep local  → upload this device's saves, replacing the cloud.
     *   Keep remote → download the cloud saves, replacing this device.
     *   Cancel      → do nothing.
     *
     * Both directions are all-or-nothing — the winning side replaces the
     * other for the whole save set, never a per-slot mix. [newerSide] is
     * context for the message only ("the cloud copy is newer", etc.); the
     * choice itself is symmetric regardless of which button (Push or
     * Pull) opened the flow.
     */
    private suspend fun confirmConflictResolution(
        conflictFiles: List<String>,
        newerSide: String,
    ): ConflictChoice = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        fun finish(choice: ConflictChoice) {
            if (cont.isActive) cont.resumeWith(Result.success(choice))
        }
        val count = conflictFiles.size
        val msg = buildString {
            append("Your device and the cloud have both changed since the last sync ")
            append("(the $newerSide copy is newer).\n\n")
            append("Conflicting file(s):\n")
            for (name in conflictFiles.take(8)) append("• ").append(name).append('\n')
            if (count > 8) append("…and ").append(count - 8).append(" more\n")
            append("\nKeep local: upload this device's saves, replacing the cloud copy.\n")
            append("Keep remote: download the cloud saves, replacing this device's copy.")
        }
        android.app.AlertDialog.Builder(this@LauncherActivity)
            .setTitle("Save conflict")
            .setMessage(msg)
            .setPositiveButton("Keep local") { _, _ -> finish(ConflictChoice.KEEP_LOCAL) }
            .setNegativeButton("Keep remote") { _, _ -> finish(ConflictChoice.KEEP_REMOTE) }
            .setNeutralButton("Cancel") { _, _ -> finish(ConflictChoice.CANCEL) }
            .setOnCancelListener { finish(ConflictChoice.CANCEL) }
            .show()
    }

    /**
     * Forced full pull (no prompt): the user chose "keep remote", so
     * download the entire cloud set, clobbering local — including files
     * where local was newer. Re-analyses from scratch because the
     * originating flow may have been a push, which has no push picture.
     */
    private suspend fun pullCloudOverLocal(c: CloudAccount) {
        val analysis = CloudSync.analyzePull(this@LauncherActivity, c)
        val items = analysis.toDownload + analysis.conflicts
        if (items.isEmpty()) {
            LauncherLog.log("Keep remote: nothing on cloud to pull")
            return
        }
        CloudSync.pullItems(this@LauncherActivity, c, items).requireCloudSuccess()
    }

    /**
     * Forced full push (no prompt): the user chose "keep local", so
     * upload the entire local set, clobbering cloud — including files
     * where cloud was newer. Re-analyses from scratch because the
     * originating flow may have been a pull, which has no push picture.
     */
    private suspend fun pushLocalOverCloud(c: CloudAccount) {
        val analysis = CloudSync.analyzePush(this@LauncherActivity, c)
        if (analysis.all.isEmpty() && analysis.toDelete.isEmpty()) {
            LauncherLog.log("Keep local: nothing local to push")
            return
        }
        CloudSync.pushItems(this@LauncherActivity, c, analysis.all, toDelete = analysis.toDelete).requireCloudSuccess()
    }

    /** Per-file failures are events, not flow exceptions. Drain all transfers before failing. */
    private suspend fun kotlinx.coroutines.flow.Flow<CloudSync.Event>.requireCloudSuccess() {
        var completed = false
        var failed = false
        collect { event ->
            when (event) {
                is CloudSync.Event.FileFailed -> failed = true
                is CloudSync.Event.Complete -> {
                    completed = true
                    failed = failed || event.failed > 0
                }
                else -> Unit
            }
        }
        check(completed && !failed) { "Cloud synchronization did not complete successfully. Check diagnostics and retry." }
    }

    // ── Settings ───────────────────────────────────────────────────────

    private fun onSettingsClicked() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    // ── Cloud-job scheduling ───────────────────────────────────────────

    /**
     * Schedules [block] as the sole in-flight cloud job. If one is
     * already running we no-op (and log) — overlapping logins on the
     * same Steam account either race for the same CM session or
     * trip Steam's "another client signed in" guard. We also
     * disable the action buttons (Pull, Push, AND Launch) while a
     * job runs so the UI matches the underlying state — in
     * particular, auto-pull at startup needs to finish before the
     * user can launch the game, or the player gets dropped into a
     * still-stale local save.
     */
    /**
     * Runs one cloud operation, with the arrow on its button replaced by a
     * spinner for the duration.
     *
     * Both operations funnel through here, so the spinner has to be told which
     * button it belongs to. The label stays put and only the arrow is swapped:
     * a button whose text changes to "Downloading..." moves its own edges
     * about, and the pair is sized to sit on one row.
     */
    private fun runCloudJob(
        spinner: ProgressBar? = null,
        button: Button? = null,
        busyLabel: Int = 0,
        block: suspend () -> Unit,
    ) {
        if (cloudJob?.isActive == true) {
            LauncherLog.log("Cloud op already running — skipping")
            return
        }
        btnPull.isEnabled = false
        btnPush.isEnabled = false
        btnLaunch.isEnabled = false
        spinner?.visibility = View.VISIBLE
        if (busyLabel != 0) button?.text = getString(busyLabel)
        cloudJob = uiScope.launch {
            try {
                block()
            } finally {
                spinner?.visibility = View.GONE
                // Both, unconditionally: cheaper than remembering which one
                // was changed, and correct if a future caller changes both.
                btnPull.text = getString(R.string.action_pull_saves)
                btnPush.text = getString(R.string.action_push_saves)
                btnLaunch.isEnabled = true
                if (account != null) {
                    btnPull.isEnabled = true
                    btnPush.isEnabled = true
                }
            }
        }
    }

    // ── Launch the game ────────────────────────────────────────────────

    private val buildSignature: String get() = BuildInstallation.signature(assets, UnityFetcher.buildKey(this))

    private fun onLaunchClicked(manualAchievementCheck: Boolean = false) {
        if (!ensureBuildReady()) return
        // Before anything else, because it is the one thing here that changes
        // what the player is about to run rather than what it will read.
        if (modsNeedBuilding()) {
            askAboutMods(manualAchievementCheck)
            return
        }
        continueLaunch(manualAchievementCheck)
    }

    /**
     * Whether the mods folder has moved on from the build that exists.
     *
     * Only the folder's contents, never the switches: turning a mod on or off
     * is applied at startup by the gate the weaver wove around it, so it is
     * already true of the build sitting on disk. Asking about that would be
     * offering a twenty-minute rebuild for something that has already
     * happened.
     */
    private fun modsNeedBuilding(): Boolean = try {
        val out = Il2cppConverter.rootFor(this)
        Mods.isStale(Mods.dir(this), out, assets)
    } catch (t: Throwable) {
        // A folder that cannot be read is not a reason to refuse to play.
        LauncherLog.log("Could not check the mods folder: $t")
        false
    }

    /**
     * The offer, not the decision.
     *
     * "No" launches: a build is twenty minutes and somebody who has just sat
     * down to play has every right to leave a newly dropped mod until later.
     * The mod is simply not in the game until they say yes, which is what the
     * dialog says rather than implies.
     */
    private fun askAboutMods(manualAchievementCheck: Boolean) {
        val mods = Mods.dir(this)
        val found = try { Mods.all(mods).size } catch (t: Throwable) { 0 }
        val what = if (found == 1) "A mod has" else "Mods have"
        android.app.AlertDialog.Builder(this)
            .setTitle("New mods detected")
            .setMessage(
                "$what been added, replaced or removed since the game was last built.\n\n" +
                    "Mods are compiled into the game, so applying the change means rebuilding. " +
                    "That takes several minutes — less than the first build, because only what " +
                    "actually changed is compiled again.\n\n" +
                    "Rebuild now, or play the build you already have?",
            )
            .setPositiveButton("Rebuild") { _, _ ->
                startActivity(
                    Intent(this, SetupActivity::class.java)
                        .putExtra(SetupActivity.EXTRA_REBUILD, true),
                )
                finish()
            }
            .setNegativeButton("Play anyway") { _, _ -> continueLaunch(manualAchievementCheck) }
            .setCancelable(true)
            .show()
    }

    /**
     * One strict preparation sequence: auto-pull, installed content, the
     * authenticated achievement service, game settings and local saves are all
     * done before GameActivity is started.
     */
    private fun continueLaunch(manualAchievementCheck: Boolean) {
        val c = account
        prepareAndLaunch(
            account = c,
            syncCloud = c != null && settings.autoPull,
            manualAchievementCheck = manualAchievementCheck,
            syncSaves = {
                if (c == null || !settings.autoPull) {
                    true
                } else {
                    LauncherLog.log("Pre-launch sync: pulling latest cloud saves…")
                    pullFlow(c, source = "pre-launch")
                }
            },
        )
    }

    /**
     * Plays a save [SaveHistoryDialog] has just restored: the same launch, but
     * with no cloud pull before it and no push after, either of which would
     * undo the restore or send it to the cloud unasked.
     */
    internal fun launchRestoredSave(credentials: TokenStore.Credentials, finished: (started: Boolean) -> Unit) {
        if (!ensureBuildReady()) {
            finished(false)
            return
        }
        prepareAndLaunch(
            account = CloudAccount.Steam(credentials),
            syncCloud = false,
            pushAfterwards = false,
            syncSaves = { true },
            finished = finished,
        )
    }

    private fun prepareAndLaunch(
        account: CloudAccount?,
        syncCloud: Boolean,
        manualAchievementCheck: Boolean = false,
        pushAfterwards: Boolean = true,
        finished: (started: Boolean) -> Unit = {},
        syncSaves: suspend () -> Boolean,
    ) {
        if (launchJob?.isActive == true) {
            LauncherLog.log("Launch preparation already running")
            finished(false)
            return
        }
        if (cloudJob?.isActive == true) {
            LauncherLog.log("Launch waiting: a cloud operation is still running")
            finished(false)
            return
        }
        // The content is not part of the build: it is the depot's own bundle
        // tree, read through <files>/aa every time the game runs, and the
        // catalog can point nowhere else. So a depot that has gone is checked
        // for here rather than being discovered by the engine as an empty
        // world. LaunchReadiness remakes the link, in case the depot moved.
        if (DepotLocation.resolve(this)?.let { PlayerImage.depotData(it) } == null) {
            LauncherLog.log("Launch aborted: the game's files are not on this device")
            missingGameFiles()
            finished(false)
            return
        }

        launchJob = uiScope.launch {
            var started = false
            try {
                val prepared = LaunchReadiness.prepare(
                    activity = this@LauncherActivity,
                    account = account,
                    settings = settings,
                    syncCloud = syncCloud,
                    manualAchievementCheck = manualAchievementCheck,
                    syncSaves = syncSaves,
                ) ?: return@launch

                // The game's process has to be able to load its own activity, and
                // GameActivity's superclass comes from a dex this app builds on the
                // device rather than from anything in the APK. When that dex is not
                // loadable the process dies before onCreate -- before the game has
                // started any of its own logging -- so the failure looks like the
                // game "just not opening" and leaves nothing behind. Asked here,
                // where it can still be fixed, rather than discovered over there,
                // where it cannot. See UnityDex.repair and issue #24.
                if (!UnityDex.playerClassesUsable(this@LauncherActivity)) {
                    val problem = repairPlayerClasses(prepared.screen)
                    if (problem != null) {
                        prepared.screen.dismiss()
                        playerClassesBroken(problem)
                        return@launch
                    }
                    // NOT checked again: a process that grafted a bad jar at
                    // startup goes on failing the check, and the first version
                    // of this repaired in a loop, several times a second.
                }
                started = startGameActivity(prepared, pushAfterwards)
            } finally {
                finished(started)
            }
        }
    }

    /** Starts the game, with every check already made. */
    private fun startGameActivity(prepared: LaunchReadiness.Prepared, pushAfterwards: Boolean): Boolean {
        // Again, because the cloud sync and the dex repair take time.
        if (!ensureBuildReady()) {
            prepared.screen.dismiss()
            return false
        }
        return try {
            prepared.screen.stage(100, "Starting Silksong", "Everything is ready")
            LauncherLog.log("Launching $UNITY_ACTIVITY_CLASS after readiness gate")

            // No FLAG_ACTIVITY_NEW_TASK / CLEAR_TASK and no finish(): Unity's
            // activity stays above this launcher in the same task so returning
            // from the game resumes this still-living :launcher process.
            val intent = Intent().apply {
                setClassName(packageName, UNITY_ACTIVITY_CLASS)
            }
            returningFromGame = pushAfterwards
            startActivity(intent)
            prepared.screen.dismiss()
            true
        } catch (t: Throwable) {
            returningFromGame = false
            LauncherLog.log("Failed to launch game: ${t.message}")
            prepared.screen.fail("Android could not start the game activity: ${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    private fun ensureBuildReady(): Boolean {
        val ready = try {
            BuildInstallation.isReady(File(filesDir, "pkg"), buildSignature)
        } catch (e: java.io.IOException) {
            LauncherLog.log("Could not check the installed build", e)
            false
        }
        if (ready) return true
        LauncherLog.log("Launch held: the game installation is incomplete or out of date")
        // An install that reads its game from a folder the user chose is
        // copied into the app on this rebuild, and that needs room it may
        // not have. Said here, where the rebuild is agreed to.
        val copying = DepotLocation.resolve(this)?.let { DepotCopy.isNeeded(this, it) } == true
        android.app.AlertDialog.Builder(this)
            .setTitle("The game needs rebuilding")
            .setMessage(
                "A previous build did not finish, or the installed game needs updating for this app.\n\n" +
                    "Resume the build before playing. Completed conversion and compilation work " +
                    "will be reused, and your game files and saves are kept." +
                    if (copying) {
                        "\n\nThis rebuild also copies the game's files into the app, which needs " +
                            "about 8 GB of free space. The folder you chose is not changed, and " +
                            "afterwards you can delete it."
                    } else "",
            )
            .setPositiveButton("Resume build") { _, _ ->
                startActivity(
                    Intent(this, SetupActivity::class.java)
                        .putExtra(SetupActivity.EXTRA_REBUILD, true),
                )
                finish()
            }
            // Here as well as on the setup screen, because "Resume build"
            // starts the port at once and that screen hides its own button
            // while one runs. An app update is what usually brings this
            // prompt up, and new game files often arrive at the same time.
            .setNeutralButton("Change game files") { _, _ ->
                startActivity(
                    Intent(this, SetupActivity::class.java)
                        .putExtra(SetupActivity.EXTRA_CHOOSE_SOURCE, true),
                )
                finish()
            }
            .setNegativeButton("Not now", null)
            .show()
        return false
    }

    /**
     * Rebuilds the player classes. Null when they are fixed, otherwise why not.
     *
     * A second or two, off the main thread because it dexes, behind the launch
     * screen. Silent when it works: this is a repair the user did not ask for
     * and does not need to know the details of, and the log has them.
     */
    private suspend fun repairPlayerClasses(screen: LaunchReadiness.Screen): String? {
        // Once per visit to this screen. Dexing the same jar a third time
        // will not help, and a repair allowed to retry itself is a loop
        // waiting for a reason to happen.
        if (repairAttempted) return "The player classes could not be made loadable."
        repairAttempted = true
        LauncherLog.log("Launch held: the player classes are not loadable")
        screen.stage(98, "Repairing the game", "Rebuilding the engine's Java classes")
        return withContext(Dispatchers.IO) { UnityDex.repair(this@LauncherActivity) }
    }

    /**
     * The game cannot be started and rebuilding its classes did not help.
     *
     * A dialog rather than a log line for the same reason as
     * [missingGameFiles]: from the outside this is the app declining to open
     * the game with no explanation. Offering the reset is offering the thing
     * that used to be the only known cure -- and saying what it costs, since
     * the depot and the saves are not part of it.
     */
    private fun playerClassesBroken(problem: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle("The game cannot be started")
            .setMessage(
                "$problem\n\n" +
                    "The engine's Java classes are built on this device, and the game " +
                    "cannot open without them. Resetting the build will make them again. " +
                    "The game's files and your saves are not affected.",
            )
            .setPositiveButton("Reset the build") { _, _ ->
                startActivity(
                    Intent(this, SetupActivity::class.java)
                        .putExtra(SetupActivity.EXTRA_RESET, true),
                )
                finish()
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    /**
     * The depot has gone since the game was built.
     *
     * Worth a dialog rather than a log line, because from the outside this
     * looks like the app breaking on its own. The content is not part of the
     * build -- it is several gigabytes, read from the app's own storage or, on
     * an install from before the game was copied there, from the folder the
     * user chose -- so losing it takes the game with it, and nothing about the
     * built engine says so.
     *
     * Nothing else is lost, and saying that matters: the toolchain, the engine
     * and the compiled objects are all still there, so supplying the files
     * again costs a rebuild and not the downloads of the first run.
     */
    private fun missingGameFiles() {
        android.app.AlertDialog.Builder(this)
            .setTitle("The game's files are missing")
            .setMessage(
                "Silksong reads its content from the game's files every time it starts, and " +
                    "they are no longer on this device, so the game cannot start.\n\n" +
                    "Download them from Steam again, or choose a folder with them. The tools " +
                    "and the engine are still here, so this will not take as long as the " +
                    "first time.",
            )
            .setPositiveButton("Find the files") { _, _ ->
                startActivity(Intent(this, SetupActivity::class.java))
                finish()
            }
            .setNegativeButton("Not now", null)
            .show()
    }
}
