package com.project.atlas.core

import java.text.Normalizer
import java.util.Locale

data class SettingSearchEntry(
    val id: String,
    val title: String,
    val category: String,
    val keywords: String,
    val actionKey: String
)

object SettingsSearchIndex {
    val ALL = listOf(
        SettingSearchEntry("context_menu", "Personalizar menu de contexto", "Geral", "menu contexto segurar link imagem", "open_context_menu"),
        SettingSearchEntry("gestures_hub", "Gestos", "Geral", "gestos swipe atalhos botoes video player volume", "open_gestures"),
        SettingSearchEntry("download_location", "Local de download", "Geral", "pasta download sdcard", "cat_general"),
        SettingSearchEntry("external_video_player", "Reprodutor de vídeo externo", "Geral", "video reprodutor player externo compartilhar", "cat_general"),
        SettingSearchEntry("general", "Motor de busca", "Geral", "google duckduckgo bing pesquisa search", "cat_general"),
        SettingSearchEntry("home_url", "Página inicial", "Geral", "home inicio wallpaper", "cat_general"),
        SettingSearchEntry("gestures", "Gestos na barra", "Geral", "swipe deslizar abas", "cat_general"),
        SettingSearchEntry("ua", "Agente de usuário", "Geral", "user agent chrome desktop mobile", "cat_general"),
        SettingSearchEntry("toolbar", "Configurações das barras", "Aparência", "barra embaixo topo padrao duas linhas flutuante ancorada ocultar mostrar auto hide cor", "open_toolbar"),
        SettingSearchEntry("menu", "Personalizar menu", "Aparência", "menu 5x2 arrastar ordem atalhos", "open_menu"),
        SettingSearchEntry("wallpaper", "Papel de parede da página inicial", "Aparência", "fundo foto imagem tema wallpaper papel de parede", "open_toolbar"),
        SettingSearchEntry("dark", "Modo escuro em sites", "Privacidade", "noturno oled amoled tema", "cat_privacy"),
        SettingSearchEntry("adblock", "Bloqueio de anúncios", "Privacidade", "adblock propaganda filtro easylist", "cat_privacy"),
        SettingSearchEntry("webrtc", "Bloquear vazamento WebRTC", "Privacidade", "ip vazamento iframe seguranca", "cat_privacy"),
        SettingSearchEntry("dnt", "Não rastrear (DNT)", "Privacidade", "rastreador privacy", "cat_privacy"),
        SettingSearchEntry("https", "Preferir HTTPS", "Privacidade", "seguro ssl tls", "cat_privacy"),
        SettingSearchEntry("cookies", "Cookies de terceiros", "Privacidade", "login sessao rastreio", "cat_privacy"),
        SettingSearchEntry("clear_now", "Limpar dados", "Dados & Armazenamento", "cache historico cookies apagar formulario", "open_clear_now"),
        SettingSearchEntry("clear_exit", "Limpar dados ao sair", "Dados & Armazenamento", "fechar sair apagar automatico", "open_clear_exit"),
        SettingSearchEntry("backup", "Exportar / Importar perfil JSON", "Dados & Armazenamento", "backup restaurar saf", "cat_advanced"),
        SettingSearchEntry("webdav", "Sincronização WebDAV", "Dados & Armazenamento", "sync nuvem nextcloud", "cat_advanced"),
        SettingSearchEntry("filters", "Listas de filtros", "Avançado", "easylist hosts assinatura", "cat_advanced"),
        SettingSearchEntry("scripts", "Scripts de usuário", "Avançado", "javascript extensao userscripts quarentena sha256", "cat_advanced"),
        SettingSearchEntry("images", "Mostrar imagens", "Avançado", "economia dados carregar fotos", "cat_advanced"),
        SettingSearchEntry("about", "Sobre o Atlas Browser", "Sobre", "versao creditos", "open_about")
    )

    fun search(query: String): List<SettingSearchEntry> {
        val q = norm(query)
        if (q.isEmpty()) return emptyList()
        return ALL.mapNotNull { entry ->
            val t = norm(entry.title)
            val k = norm(entry.keywords)
            val c = norm(entry.category)
            val score = when {
                t.startsWith(q) -> 100
                t.contains(q) -> 75
                k.contains(q) -> 55
                c.contains(q) -> 40
                isSubsequence(q, t) -> 25
                else -> 0
            }
            if (score > 0) entry to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun norm(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFD)
        return n.replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT).trim()
    }

    private fun isSubsequence(sub: String, full: String): Boolean {
        var i = 0
        for (ch in full) {
            if (i < sub.length && ch == sub[i]) i++
        }
        return i == sub.length
    }
}
