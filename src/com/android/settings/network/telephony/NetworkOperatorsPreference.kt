/*
 * Copyright (C) 2026 Paranoid Android
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.network.telephony

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.android.settings.R
import com.android.settings.Settings.NetworkSelectActivity
import com.android.settingslib.metadata.PreferenceAvailabilityProvider
import com.android.settingslib.metadata.PreferenceLifecycleContext
import com.android.settingslib.metadata.PreferenceLifecycleProvider
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability
import com.android.settingslib.preference.PreferenceBinding

/** Automatically select the mobile network operator. */
class AutoSelectNetworkPreference(
    private val context: Context,
    private val subId: Int,
) : PreferenceMetadata, PreferenceBinding, PreferenceAvailabilityProvider, PreferenceLifecycleProvider {

    override val key: String
        get() = KEY

    override val purpose: Int
        get() = R.string.auto_select_network_purpose

    override val availabilityDescription =
        "The subscription must support manual network selection."

    override val title: Int
        get() = R.string.select_automatically

    override fun getAvailabilityStability() = PreconditionStability.UNSTABLE

    override fun isAvailable(context: Context) =
        MobileNetworkUtils.shouldDisplayNetworkSelectOptions(context, subId)

    override fun createWidget(context: Context): Preference =
        SwitchPreferenceCompat(context).apply { isPersistent = false }

    override fun bind(preference: Preference, metadata: PreferenceMetadata) {
        super.bind(preference, metadata)
        (preference as SwitchPreferenceCompat).isChecked = isAutomatic
    }

    override fun onCreate(context: PreferenceLifecycleContext) {
        context.requirePreference<SwitchPreferenceCompat>(key).onPreferenceChangeListener =
            Preference.OnPreferenceChangeListener { preference, newValue ->
                val automatic = newValue as Boolean
                if (automatic) {
                    telephonyManager.setNetworkSelectionModeAutomatic()
                } else {
                    context.startActivity(
                        Intent(context, NetworkSelectActivity::class.java)
                            .putExtra(Settings.EXTRA_SUB_ID, subId)
                    )
                }
                (preference as SwitchPreferenceCompat).isChecked = automatic
                false
            }
    }

    private val telephonyManager: TelephonyManager
        get() = context.getSystemService(TelephonyManager::class.java)
            .createForSubscriptionId(subId)

    private val isAutomatic: Boolean
        get() = telephonyManager.networkSelectionMode ==
            TelephonyManager.NETWORK_SELECTION_MODE_AUTO

    companion object {
        const val KEY = "auto_select_key"
    }
}

/** Opens the manual network operator selection screen. */
class ChooseNetworkPreference(
    private val context: Context,
    private val subId: Int,
) : PreferenceMetadata, PreferenceBinding, PreferenceAvailabilityProvider {

    override val key: String
        get() = KEY

    override val purpose: Int
        get() = R.string.choose_network_purpose

    override val availabilityDescription =
        "The subscription must support manual network selection."

    override val title: Int
        get() = R.string.choose_network_title

    override fun getAvailabilityStability() = PreconditionStability.UNSTABLE

    override fun isAvailable(context: Context) =
        MobileNetworkUtils.shouldDisplayNetworkSelectOptions(context, subId)

    override fun createWidget(context: Context): Preference =
        Preference(context).apply {
            intent = Intent(context, NetworkSelectActivity::class.java)
                .putExtra(Settings.EXTRA_SUB_ID, subId)
        }

    companion object {
        const val KEY = "choose_network_key"
    }
}
