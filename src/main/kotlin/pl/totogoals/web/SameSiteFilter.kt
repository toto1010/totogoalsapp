package pl.totogoals.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.net.URI

/**
 * The app has no login, so any web page open in a browser on this network could post to it.
 * Browsers name the sending page in Origin; changes sent from another site are refused.
 */
@Component
class SameSiteFilter : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val origin = request.getHeader("Origin")
        val changes = request.method !in setOf("GET", "HEAD", "OPTIONS")
        if (changes && origin != null && host(origin) != request.getHeader("Host")) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Request came from another site")
            return
        }
        chain.doFilter(request, response)
    }

    private fun host(origin: String): String? = runCatching { URI(origin).authority }.getOrNull()
}
