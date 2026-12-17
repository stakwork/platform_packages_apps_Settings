package com.android.settings.system.stadeumvoice

import android.app.settings.SettingsEnums
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.android.settings.R
import com.android.settings.core.InstrumentedFragment
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

/**
 * Searchable local action audit-log viewer for Stadeum Voice, displaying the SHA-256
 * chain-integrity badge and append-only action history.
 */
class StadeumVoiceAuditLogFragment : InstrumentedFragment() {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val displayed = ArrayList<StadeumVoiceAuditReader.AuditRecord>()

    private var badgeView: TextView? = null
    private var searchInput: EditText? = null
    private var emptyView: TextView? = null
    private var listView: ListView? = null
    private var adapter: ArrayAdapter<StadeumVoiceAuditReader.AuditRecord>? = null

    override fun getMetricsCategory(): Int = SettingsEnums.PAGE_VISIBLE

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val root = inflater.inflate(R.layout.stadeum_voice_audit_log, container, false)
        badgeView = root.findViewById(R.id.audit_integrity_badge)
        searchInput = root.findViewById(R.id.audit_search_input)
        emptyView = root.findViewById(R.id.audit_empty_view)
        listView = root.findViewById(R.id.audit_entries_list)

        val dateFmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
        adapter = object : ArrayAdapter<StadeumVoiceAuditReader.AuditRecord>(
            requireContext(),
            R.layout.stadeum_voice_audit_item,
            displayed,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(context)
                    .inflate(R.layout.stadeum_voice_audit_item, parent, false)
                val item = getItem(position) ?: return view
                view.findViewById<TextView>(R.id.audit_item_action).text =
                    "#${item.sequence}  ${item.actionId}"
                view.findViewById<TextView>(R.id.audit_item_tier_outcome).text =
                    "${item.safetyTier} · ${item.outcome}"
                view.findViewById<TextView>(R.id.audit_item_detail).text = item.detail
                val shortHash = if (item.entryHash.length >= 12) item.entryHash.substring(0, 12) else item.entryHash
                view.findViewById<TextView>(R.id.audit_item_meta).text =
                    "${dateFmt.format(Date(item.timestampMs))} · ${item.actor} · sha256:$shortHash"
                return view
            }
        }
        listView?.adapter = adapter

        searchInput?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                loadEntries(s?.toString().orEmpty())
            }
        })

        return root
    }

    override fun onResume() {
        super.onResume()
        activity?.setTitle(R.string.stadeum_voice_audit_viewer_title)
        loadIntegrityBadge()
        loadEntries(searchInput?.text?.toString().orEmpty())
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun loadIntegrityBadge() {
        val ctx = context ?: return
        ioExecutor.execute {
            val status = StadeumVoiceAuditReader.verify(ctx)
            activity?.runOnUiThread {
                val badge = badgeView ?: return@runOnUiThread
                when (status) {
                    is StadeumVoiceAuditReader.IntegrityStatus.Valid -> {
                        if (status.entryCount == 0) {
                            badge.text = getString(R.string.stadeum_voice_audit_integrity_empty)
                        } else {
                            val shortHead = status.headHash.take(12)
                            badge.text = getString(
                                R.string.stadeum_voice_audit_integrity_valid,
                                status.entryCount,
                                shortHead,
                            )
                        }
                    }
                    is StadeumVoiceAuditReader.IntegrityStatus.Tampered -> {
                        badge.text = getString(
                            R.string.stadeum_voice_audit_integrity_tampered,
                            status.sequence,
                            status.reason,
                        )
                    }
                    StadeumVoiceAuditReader.IntegrityStatus.Unavailable -> {
                        badge.text = getString(R.string.stadeum_voice_audit_integrity_unavailable)
                    }
                }
            }
        }
    }

    private fun loadEntries(query: String) {
        val ctx = context ?: return
        ioExecutor.execute {
            val records = StadeumVoiceAuditReader.query(ctx, searchQuery = query)
            activity?.runOnUiThread {
                displayed.clear()
                displayed.addAll(records)
                adapter?.notifyDataSetChanged()
                emptyView?.visibility = if (displayed.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }
}
