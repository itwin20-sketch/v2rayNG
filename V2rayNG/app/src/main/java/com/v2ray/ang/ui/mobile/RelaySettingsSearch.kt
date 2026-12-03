package com.v2ray.ang.ui.mobile

import com.v2ray.ang.R

internal data class RelaySettingMatch(val category: RelaySettingsCategory, val title: Int)

internal val settingsGroups = listOf(
    R.string.relay_settings_connection to listOf(RelaySettingsCategory.Smart, RelaySettingsCategory.Apps, RelaySettingsCategory.Vpn),
    R.string.relay_settings_appearance_group to listOf(RelaySettingsCategory.Personalization),
    R.string.relay_settings_tools_group to listOf(RelaySettingsCategory.Doctor, RelaySettingsCategory.Ping),
    R.string.relay_settings_system_group to listOf(RelaySettingsCategory.Backup, RelaySettingsCategory.Privacy,
        RelaySettingsCategory.Battery, RelaySettingsCategory.Update, RelaySettingsCategory.Advanced, RelaySettingsCategory.About),
)

internal val relaySettingsParameters = listOf(
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.relay_ping_settings),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.relay_ping_method),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.relay_ping_timeout),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.relay_ping_endpoint),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.relay_ping_custom_endpoint),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.title_pref_delay_test_url),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.title_pref_real_ping_concurrency),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.relay_ping_unavailable_last),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.browser_sort_ping),
    RelaySettingMatch(RelaySettingsCategory.Ping, R.string.browser_hide_unavailable),
    RelaySettingMatch(RelaySettingsCategory.Density, R.string.relay_catalog_density),
    RelaySettingMatch(RelaySettingsCategory.Gestures, R.string.relay_tab_swipes),
    RelaySettingMatch(RelaySettingsCategory.Gestures, R.string.relay_gestures),
    RelaySettingMatch(RelaySettingsCategory.Gestures, R.string.relay_haptics),
    RelaySettingMatch(RelaySettingsCategory.Interface, R.string.title_pref_speed_enabled),
    RelaySettingMatch(RelaySettingsCategory.Interface, R.string.title_pref_confirm_remove),
    RelaySettingMatch(RelaySettingsCategory.Interface, R.string.title_pref_group_all_display),
    RelaySettingMatch(RelaySettingsCategory.Interface, R.string.title_language),
    RelaySettingMatch(RelaySettingsCategory.Interface, R.string.title_pref_ui_mode_night),
    RelaySettingMatch(RelaySettingsCategory.Interface, R.string.relay_notification_settings),
    RelaySettingMatch(RelaySettingsCategory.Interface, R.string.relay_appearance_theme_colors),
    RelaySettingMatch(RelaySettingsCategory.Vpn, R.string.title_pref_ipv6_enabled),
    RelaySettingMatch(RelaySettingsCategory.Vpn, R.string.title_pref_prefer_ipv6),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_local_dns_enabled),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_fake_dns_enabled),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_vpn_dns),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_append_http_proxy),
    RelaySettingMatch(RelaySettingsCategory.Vpn, R.string.title_pref_vpn_bypass_lan),
    RelaySettingMatch(RelaySettingsCategory.Vpn, R.string.title_pref_vpn_interface_address),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_vpn_mtu),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_use_hev_tunnel),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_hev_tunnel_loglevel),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_hev_tunnel_rw_timeout),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_core_settings),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_user_asset_setting),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_sniffing_enabled),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_route_only_enabled),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_enable_local_proxy),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_proxy_sharing_enabled),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_dynamic_socks_port),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_socks_port),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_socks_username),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_socks_password),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_socks_enable_udp),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_remote_dns),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_domestic_dns),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_dns_parallel_query),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_dns_serve_stale),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_dns_validate_region),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_dns_hosts),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_core_loglevel),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_outbound_domain_resolve_method),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_hysteria_port_hopping_interval),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_mux_settings),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_mux_enabled),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_mux_concurrency),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_mux_xudp_concurrency),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_mux_xudp_quic),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_fragment_settings),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_fragment_search),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_advanced_transport),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_advanced_dns),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_advanced_tunnel),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_advanced_local_proxy),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_noise_enabled),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_noise_type),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_noise_packet),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_noise_delay),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_noise_rand),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_noise_rand_range),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_fragment_enabled),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_fragment_packets),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_fragment_length),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_fragment_interval),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_fragment_maxsplit),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.relay_advanced_balancing),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_observatory_least_ping_interval),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_observatory_least_load_interval),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_observatory_least_load_method),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_observatory_least_load_sampling),
    RelaySettingMatch(RelaySettingsCategory.Core, R.string.title_pref_observatory_least_load_timeout),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_is_booted),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_system_vpn_settings),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.summary_system_vpn_settings),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_pref_ip_api_url),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_mode),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_mode_help),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_root_mode_enabled),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_root_lan_sharing),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_subscription_settings),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_manual_add),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_service_restart),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.title_export_all),
    RelaySettingMatch(RelaySettingsCategory.Advanced, R.string.relay_diagnostics),
    RelaySettingMatch(RelaySettingsCategory.FontSize, R.string.relay_font_size),
    RelaySettingMatch(RelaySettingsCategory.ControlPanel, R.string.relay_control_panel),
    RelaySettingMatch(RelaySettingsCategory.Privacy, R.string.relay_lock_timeout),
    RelaySettingMatch(RelaySettingsCategory.Privacy, R.string.relay_lock_now),
    RelaySettingMatch(RelaySettingsCategory.Privacy, R.string.relay_secure_screen),
)

internal fun matchesRelaySetting(query: String, text: String): Boolean =
    query.trim().split(Regex("\\s+")).all { text.contains(it, ignoreCase = true) }

internal fun RelaySettingsCategory.settingsParent(): RelaySettingsCategory = when (this) {
    RelaySettingsCategory.Interface, RelaySettingsCategory.FontSize, RelaySettingsCategory.Density,
    RelaySettingsCategory.ControlPanel, RelaySettingsCategory.Gestures -> RelaySettingsCategory.Personalization
    RelaySettingsCategory.Core -> RelaySettingsCategory.Advanced
    else -> this
}


internal fun settingsAnchorFor(title: Int?): Int? = when (title) {
    R.string.title_fragment_settings, R.string.relay_fragment_search -> R.string.title_pref_fragment_enabled
    else -> title
}
