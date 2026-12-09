package com.lu.browser

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import org.mozilla.geckoview.StorageController

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportFragmentManager.beginTransaction()
            .replace(android.R.id.content, SettingsFragment())
            .commit()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    class SettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)

            findPreference<Preference>("clear_data")?.setOnPreferenceClickListener {
                AlertDialog.Builder(requireContext())
                    .setTitle("Limpar cookies e cache?")
                    .setMessage("Você será desconectado dos sites.")
                    .setPositiveButton("Limpar") { _, _ ->
                        val flags = StorageController.ClearFlags.COOKIES or
                            StorageController.ClearFlags.NETWORK_CACHE or
                            StorageController.ClearFlags.IMAGE_CACHE or
                            StorageController.ClearFlags.DOM_STORAGES
                        Gecko.runtime(requireContext()).storageController.clearData(flags)
                        Toast.makeText(requireContext(), "Limpo", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
                true
            }

            findPreference<Preference>("clear_history")?.setOnPreferenceClickListener {
                Store(requireContext()).clearHistory()
                Toast.makeText(requireContext(), "Histórico limpo", Toast.LENGTH_SHORT).show()
                true
            }

            findPreference<Preference>("check_update")?.setOnPreferenceClickListener {
                Updater.check(requireActivity(), manual = true)
                true
            }

            findPreference<Preference>("about")?.summary =
                "LuBrowser ${BuildConfig.VERSION_NAME} • motor GeckoView (Firefox)"
        }
    }
}
