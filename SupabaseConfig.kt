package com.mydairy.admin

object SupabaseConfig {
    const val SUPABASE_URL = "https://jhjbtilehefwgbmccazg.supabase.co"
    const val SUPABASE_ANON_KEY = "sb_publishable_wn6ICa_khlFrxbOcDfbdew_d4jUNdR4"

    // Tables & RPC endpoints
    const val TABLE_MEMBERS = "members"
    const val TABLE_SETTINGS = "dairy_settings"
    const val TABLE_LINK_STATUS = "device_link_status"
    const val TABLE_LIVE_READINGS = "milk_readings_live"
    const val TABLE_COLLECTIONS = "milk_collections"
    const val TABLE_AUDIT_LOG = "collection_audit_log"
    const val TABLE_DISPATCH_LOGS = "dispatch_logs"

    const val RPC_REGISTER = "register_customer"
    const val RPC_LOGIN = "login_customer"
    const val RPC_UPDATE_SIMPLE_BT = "update_simple_bt_status"
    const val RPC_SEND_LIVE_READING = "send_live_reading"
}
