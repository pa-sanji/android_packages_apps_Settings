/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settings.system

import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.icu.text.ListFormatter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings.Global
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.Toast
import androidx.preference.Preference
import com.android.internal.logging.nano.MetricsProto.MetricsEvent
import com.android.settings.R
import com.android.settings.SettingsPreferenceFragment
import com.android.settings.search.BaseSearchIndexProvider
import com.android.settingslib.search.SearchIndexable
import com.android.settingslib.widget.MainSwitchPreference
import java.util.concurrent.Executors

@SearchIndexable
class HybridRenderingSettings : SettingsPreferenceFragment() {

    private data class AppEntry(
        val packageName: String,
        val label: String,
        val isSystem: Boolean,
    )

    private lateinit var mainSwitch: MainSwitchPreference
    private lateinit var systemUiPreference: Preference
    private lateinit var launcherPreference: Preference
    private lateinit var appsPreference: Preference

    private var apps: List<AppEntry> = emptyList()
    private var appsLoaded = false
    private var picker: AlertDialog? = null
    private var request = 0

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addPreferencesFromResource(R.xml.hybrid_rendering)

        mainSwitch = findPreference(Global.HYBRID_RENDERING)!!
        systemUiPreference = findPreference(Global.HYBRID_RENDERING_SYSTEMUI)!!
        launcherPreference = findPreference(Global.HYBRID_RENDERING_LAUNCHER)!!
        appsPreference = findPreference(Global.HYBRID_RENDERING_APPS)!!

        val enabled = Global.getInt(requireContext().contentResolver, Global.HYBRID_RENDERING, 0) == 1
        mainSwitch.isChecked = enabled
        updateDependentState(enabled)

        mainSwitch.setOnPreferenceChangeListener { _, newValue ->
            val checked = newValue as Boolean
            val saved = Global.putInt(
                requireContext().contentResolver,
                Global.HYBRID_RENDERING,
                if (checked) 1 else 0
            )
            if (saved) {
                updateDependentState(checked)
            } else {
                Toast.makeText(
                    requireContext(),
                    R.string.hybrid_rendering_save_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
            saved
        }

        appsPreference.setOnPreferenceClickListener {
            pickApps()
            true
        }
    }

    private fun updateDependentState(enabled: Boolean) {
        systemUiPreference.isEnabled = enabled
        launcherPreference.isEnabled = enabled
        appsPreference.isEnabled = enabled && appsLoaded
    }

    private fun selected(resolver: ContentResolver): Set<String> =
        Global.getString(resolver, Global.HYBRID_RENDERING_APPS)
            .orEmpty()
            .split(':')
            .filter(String::isNotEmpty)
            .toSet()

    override fun onResume() {
        super.onResume()
        val context = requireContext()
        val generation = ++request
        appsLoaded = false
        updateDependentState(mainSwitch.isChecked)

        executor.execute {
            val pm = context.packageManager
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val home = pm.getHomeActivities(mutableListOf())?.packageName
                ?: pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            val systemUi = ComponentName.unflattenFromString(
                context.getString(com.android.internal.R.string.config_systemUIServiceComponent)
            )?.packageName
            val reserved = setOfNotNull("android", home, systemUi)

            val loaded = pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
                .asSequence()
                .filter { it.packageName !in reserved }
                .map { info ->
                    val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val label = info.loadLabel(pm).toString().ifEmpty { info.packageName }
                    AppEntry(info.packageName, label, isSystem)
                }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
                .toList()

            mainHandler.post {
                if (generation != request || !isResumed) return@post
                apps = loaded
                appsLoaded = true
                updateSummary(selected(context.contentResolver))
                updateDependentState(mainSwitch.isChecked)
            }
        }
    }

    override fun onPause() {
        picker?.dismiss()
        picker = null
        super.onPause()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun updateSummary(packages: Set<String>) {
        val labels = apps.filter { it.packageName in packages }.map { it.label }
        appsPreference.summary = if (labels.isEmpty()) {
            getString(R.string.hybrid_rendering_no_apps_selected)
        } else {
            resources.getQuantityString(
                R.plurals.hybrid_rendering_selection,
                labels.size,
                labels.size,
                ListFormatter.getInstance().format(labels)
            )
        }
    }

    private fun pickApps() {
        val context = requireContext()
        val resolver = context.contentResolver
        val chosen = selected(resolver).toMutableSet()
        val showSystemInitially = apps.any { it.isSystem && it.packageName in chosen }

        val dp = context.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(8), px(16), 0)
        }

        val visibleApps = mutableListOf<AppEntry>()
        fun rebuildList(showSystem: Boolean) {
            visibleApps.clear()
            visibleApps.addAll(apps.filter { showSystem || !it.isSystem || it.packageName in chosen })
        }
        rebuildList(showSystemInitially)

        val listView = ListView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                px(380)
            )
        }

        val adapter = object : ArrayAdapter<AppEntry>(context, 0, visibleApps) {
            override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View {
                val cb = (convertView as? CheckBox) ?: CheckBox(context).apply {
                    setPadding(px(8), px(10), px(8), px(10))
                }
                val item = getItem(position)!!
                cb.setOnCheckedChangeListener(null)
                cb.text = "${item.label}\n${item.packageName}"
                cb.isChecked = item.packageName in chosen
                cb.setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) chosen.add(item.packageName) else chosen.remove(item.packageName)
                }
                return cb
            }
        }
        listView.adapter = adapter

        val systemToggle = Switch(context).apply {
            text = getString(R.string.hybrid_rendering_show_system)
            isChecked = showSystemInitially
            setPadding(px(8), px(8), px(8), px(12))
            setOnCheckedChangeListener { _, isChecked ->
                rebuildList(isChecked)
                adapter.notifyDataSetChanged()
            }
        }

        container.addView(systemToggle)
        container.addView(listView)

        picker?.dismiss()
        picker = AlertDialog.Builder(context)
            .setTitle(R.string.hybrid_rendering_apps)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = apps.map { it.packageName }.filter { it in chosen }.joinToString(":")
                if (Global.putString(resolver, Global.HYBRID_RENDERING_APPS, value)) {
                    updateSummary(chosen)
                } else {
                    Toast.makeText(
                        context,
                        R.string.hybrid_rendering_save_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    override fun getMetricsCategory(): Int = MetricsEvent.VIEW_UNKNOWN

    companion object {
        @JvmField
        val SEARCH_INDEX_DATA_PROVIDER = BaseSearchIndexProvider(R.xml.hybrid_rendering)
    }
}
