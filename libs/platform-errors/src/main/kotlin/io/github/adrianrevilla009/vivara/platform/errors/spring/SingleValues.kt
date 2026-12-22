package io.github.adrianrevilla009.vivara.platform.errors.spring

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.DefaultParameterNameDiscoverer
import org.springframework.core.MethodParameter
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor

/**
 * Refuses a query parameter that is given twice, or empty where anything
 * but a single text belongs. Spring would take the first value, or act as if there was
 * none, and the caller would never learn that part of the request was ignored.
 */
class SingleValues : HandlerInterceptor {
    override fun preHandle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
    ): Boolean {
        if (handler is HandlerMethod) {
            handler.methodParameters.forEach { refuseAmbiguous(it, request) }
        }
        return true
    }

    private fun refuseAmbiguous(
        parameter: MethodParameter,
        request: HttpServletRequest,
    ) {
        val name = parameter.queryName() ?: return
        val values = request.getParameterValues(name) ?: return
        val type = parameter.parameterType
        val repeated = values.size > 1 && !type.isArray && !Iterable::class.java.isAssignableFrom(type)
        val empty = values.any(String::isEmpty) && type != String::class.java
        if (repeated || empty) {
            throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$name' is not valid.")
        }
    }

    private fun MethodParameter.queryName(): String? =
        getParameterAnnotation(RequestParam::class.java)?.let {
            initParameterNameDiscovery(DefaultParameterNameDiscoverer())
            it.name.ifEmpty { it.value }.ifEmpty { parameterName }
        }
}
