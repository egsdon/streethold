package io.streethold.backend.common

import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.error.ApiProblem
import io.streethold.contracts.api.error.ErrorCodes
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.util.unit.DataSize
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.ServletRequestBindingException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.resource.NoResourceFoundException
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.MultipartException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import io.streethold.contracts.api.error.FieldError
import java.time.DateTimeException

@RestControllerAdvice
class ApiExceptionHandler(
    @Value("\${spring.servlet.multipart.max-file-size}") private val maxUpload: DataSize,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val problemJson = MediaType.parseMediaType(ApiPaths.PROBLEM_CONTENT_TYPE)

    @ExceptionHandler(ApiException::class)
    fun api(e: ApiException, req: HttpServletRequest): ResponseEntity<ApiProblem> {
        val problem = e.toProblem(req.requestURI)
        val builder = ResponseEntity.status(problem.status).contentType(problemJson)
        e.retryAfterSeconds?.let { builder.header(HttpHeaders.RETRY_AFTER, it.toString()) }
        return builder.body(problem)
    }

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(e: HttpMessageNotReadableException, req: HttpServletRequest) = respond(
        ApiProblem(
            title = "Malformed request",
            status = 400,
            code = ErrorCodes.MALFORMED_REQUEST,
            detail = "The request body is missing, not valid JSON, or has fields of the wrong type.",
            instance = req.requestURI,
        ),
    )

    /**
     * A date or time in the body that doesn't parse is a malformed request (400), not a server error. The kotlinx
     * date/time types throw an internal [IllegalArgumentException] subclass wrapping a [DateTimeException], so the cause
     * chain is checked; any other [IllegalArgumentException] keeps the unexpected-error behaviour (500, logged).
     */
    @ExceptionHandler(DateTimeException::class, IllegalArgumentException::class)
    fun badValue(e: RuntimeException, req: HttpServletRequest): ResponseEntity<ApiProblem> {
        if (e is DateTimeException || generateSequence(e.cause) { it.cause }.any { it is DateTimeException }) {
            // Said in the log too: a date the server itself got wrong would look the same.
            log.warn("A date or time that doesn't parse on {} {}: {}", req.method, req.requestURI, e.javaClass.name)
            return respond(
                ApiProblem(
                    title = "Malformed request",
                    status = 400,
                    code = ErrorCodes.MALFORMED_REQUEST,
                    detail = "A date or time in the request body is not in the expected format.",
                    instance = req.requestURI,
                ),
            )
        }
        return unexpected(e, req)
    }

    /** A missing or unbindable query parameter, header or cookie: a malformed request (400), not a server error. */
    @ExceptionHandler(ServletRequestBindingException::class)
    fun binding(req: HttpServletRequest) = respond(
        ApiProblem(
            title = "Malformed request",
            status = 400,
            code = ErrorCodes.MALFORMED_REQUEST,
            detail = "A required query parameter or header is missing or has the wrong type.",
            instance = req.requestURI,
        ),
    )

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun mediaType(req: HttpServletRequest) = respond(
        ApiProblem(title = "Unsupported media type", status = 415, code = ErrorCodes.MALFORMED_REQUEST, instance = req.requestURI),
    )

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun method(req: HttpServletRequest) = respond(
        ApiProblem(title = "Method not allowed", status = 405, code = ErrorCodes.NOT_FOUND, instance = req.requestURI),
    )

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun tooLarge(req: HttpServletRequest) = respond(
        ApiProblem(
            title = "File too large",
            status = 413,
            code = ErrorCodes.FILE_TOO_LARGE,
            detail = "Uploads can be at most ${maxUpload.toMegabytes()} MB. Split large exports into parts.",
            instance = req.requestURI,
        ),
    )

    @ExceptionHandler(MultipartException::class, MissingServletRequestPartException::class)
    fun badUpload(req: HttpServletRequest) = respond(
        ApiProblem(
            title = "Malformed upload",
            status = 400,
            code = ErrorCodes.MALFORMED_REQUEST,
            detail = "Send multipart/form-data with the file in a part named \"file\".",
            instance = req.requestURI,
        ),
    )

    /** A path id that is not a UUID can't name anything: 404. A bad query parameter: 400. */
    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun typeMismatch(e: MethodArgumentTypeMismatchException, req: HttpServletRequest) = respond(
        if (e.parameter.hasParameterAnnotation(PathVariable::class.java)) {
            ApiProblem(title = "Not found", status = 404, code = ErrorCodes.NOT_FOUND, instance = req.requestURI)
        } else {
            ApiProblem(
                title = "Validation failed",
                status = 400,
                code = ErrorCodes.VALIDATION_FAILED,
                detail = "Invalid value for '${e.name}'.",
                instance = req.requestURI,
                fieldErrors = listOf(FieldError(e.name, "INVALID", "Invalid value.")),
            )
        },
    )

    @ExceptionHandler(NoResourceFoundException::class)
    fun notFound(req: HttpServletRequest) = respond(
        ApiProblem(title = "Not found", status = 404, code = ErrorCodes.NOT_FOUND, instance = req.requestURI),
    )

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception, req: HttpServletRequest): ResponseEntity<ApiProblem> {
        log.error("Unhandled error on {} {}", req.method, req.requestURI, e)
        return respond(
            ApiProblem(
                title = "Internal error",
                status = HttpStatus.INTERNAL_SERVER_ERROR.value(),
                code = ErrorCodes.INTERNAL_ERROR,
                instance = req.requestURI,
            ),
        )
    }

    private fun respond(problem: ApiProblem): ResponseEntity<ApiProblem> =
        ResponseEntity.status(problem.status).contentType(problemJson).body(problem)
}
