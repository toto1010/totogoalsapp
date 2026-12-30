package pl.totogoals.web

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.validation.BindingResult
import org.springframework.web.bind.annotation.*
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.mvc.support.RedirectAttributes
import jakarta.servlet.http.HttpServletRequest
import pl.totogoals.GoalForm
import pl.totogoals.GoalService
import pl.totogoals.SubgoalService
import pl.totogoals.data.GoalRepository
import pl.totogoals.data.SubgoalRepository
import pl.totogoals.domain.*
import pl.totogoals.today
import pl.totogoals.weight.WeightAppClient
import pl.totogoals.weight.WeightSync
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate

/** Only paths inside this app; anything else falls back to the start page. */
internal fun safeBack(back: String?): String =
    back?.takeIf { it.startsWith("/") && !it.startsWith("//") && !it.contains('\\') } ?: "/"

private fun redirect(back: String?) = "redirect:" + safeBack(back)

@Controller
class PageController(private val views: ViewBuilder, private val clock: Clock) {
    @GetMapping("/")
    fun today(model: Model): String {
        model.addAttribute("page", views.today())
        model.addAttribute("today", clock.today())
        return "today"
    }

    @GetMapping("/year")
    fun year() = "redirect:/year/${views.defaultYear()}"

    @GetMapping("/year/{year}")
    fun year(@PathVariable year: Int, model: Model): String {
        if (year !in 2000..2100) throw NotFound("Year")
        model.addAttribute("page", views.year(year))
        return "year"
    }
}

@Controller
class GoalController(
    private val service: GoalService,
    private val goals: GoalRepository,
    private val views: ViewBuilder,
    private val weightApp: WeightAppClient,
    private val weightSync: WeightSync,
    private val clock: Clock,
) {
    @GetMapping("/goals/new")
    fun new(@RequestParam(required = false) year: Int?, model: Model): String {
        val form = GoalForm().apply { this.year = year ?: views.defaultYear() }
        return form(model, form, null)
    }

    /** Reached by refreshing after a rejected new goal. */
    @GetMapping("/goals")
    fun list() = "redirect:/year"

    @PostMapping("/goals")
    fun create(@ModelAttribute("form") form: GoalForm, errors: BindingResult, model: Model): Any =
        submit(form, errors, model, null) { "redirect:/goals/${service.create(form)}" }

    @GetMapping("/goals/{id}")
    fun show(@PathVariable id: Long, model: Model): String {
        model.addAttribute("page", views.goal(id))
        model.addAttribute("today", clock.today())
        return "goal"
    }

    @GetMapping("/goals/{id}/edit")
    fun edit(@PathVariable id: Long, model: Model): String = form(model, service.formOf(goals.goal(id)), id)

    @PostMapping("/goals/{id}")
    fun update(@PathVariable id: Long, @ModelAttribute("form") form: GoalForm, errors: BindingResult, model: Model): Any =
        submit(form, errors, model, id) {
            service.update(id, form)
            "redirect:/goals/$id"
        }

    @PostMapping("/goals/{id}/status")
    fun status(@PathVariable id: Long, @RequestParam status: GoalStatus): String {
        goals.setStatus(id, status)
        return "redirect:/goals/$id"
    }

    @PostMapping("/goals/{id}/delete")
    fun delete(@PathVariable id: Long): String {
        val year = goals.goal(id).year
        goals.deleteGoal(id)
        return "redirect:/year/$year"
    }

    @PostMapping("/goals/{id}/read-weight")
    fun readWeight(@PathVariable id: Long): String {
        weightSync.sync(goals.goal(id))
        return "redirect:/goals/$id"
    }

    @PostMapping("/goals/{id}/check-ins")
    fun checkIn(
        @PathVariable id: Long,
        @RequestParam(required = false) date: LocalDate?,
        @RequestParam(defaultValue = "DAY") scope: CommentScope,
        @RequestParam(defaultValue = "") body: String,
        @RequestParam(required = false) value: BigDecimal?,
        @RequestParam(required = false) back: String?,
        flash: RedirectAttributes,
    ): String {
        service.checkIn(id, date, scope, body, value)
        flash.addFlashAttribute("notice", "Check-in saved.")
        return redirect(back)
    }

    @PostMapping("/comments/{id}/delete")
    fun deleteComment(@PathVariable id: Long, @RequestParam(required = false) back: String?): String {
        goals.deleteComment(id)
        return redirect(back)
    }

    @PostMapping("/measurements/{id}/delete")
    fun deleteMeasurement(@PathVariable id: Long, @RequestParam(required = false) back: String?): String {
        goals.deleteMeasurement(id)
        return redirect(back)
    }

    private fun submit(form: GoalForm, errors: BindingResult, model: Model, id: Long?, save: () -> String): Any {
        val message = if (errors.hasErrors()) {
            "Check the numbers and dates: ${errors.fieldErrors.joinToString { it.field }}."
        } else {
            try {
                return save()
            } catch (e: InputError) {
                e.message
            }
        }
        model.addAttribute("error", message)
        return ModelAndView(form(model, form, id), model.asMap(), HttpStatus.UNPROCESSABLE_CONTENT)
    }

    private fun form(model: Model, form: GoalForm, id: Long?): String {
        model.addAttribute("form", form)
        model.addAttribute("goalId", id)
        model.addAttribute("categories", goals.categories())
        model.addAttribute("weightAvailable", weightApp.configured || form.source == ValueSource.WEIGHT_APP)
        return "goal-form"
    }
}

@Controller
class SubgoalController(private val service: SubgoalService, private val subgoals: SubgoalRepository) {
    @PostMapping("/goals/{id}/subgoals")
    fun add(
        @PathVariable id: Long,
        @RequestParam title: String,
        @RequestParam period: Period,
        @RequestParam(required = false) date: LocalDate?,
        @RequestParam(defaultValue = "1") times: Int,
        @RequestParam(defaultValue = "false") repeats: Boolean,
    ): String {
        service.add(id, title, period, date, times, repeats)
        return "redirect:/goals/$id"
    }

    @PostMapping("/subgoals/{id}/done")
    fun done(@PathVariable id: Long, @RequestParam delta: Int, @RequestParam(required = false) back: String?): String {
        service.changeDone(id, delta)
        return redirect(back)
    }

    @PostMapping("/subgoals/{id}/move")
    fun move(@PathVariable id: Long, @RequestParam(required = false) back: String?): String {
        service.moveToNow(id)
        return redirect(back)
    }

    @PostMapping("/subgoals/{id}/delete")
    fun delete(@PathVariable id: Long, @RequestParam(required = false) back: String?): String {
        service.delete(id)
        return redirect(back)
    }

    @PostMapping("/recurrences/{id}/stop")
    fun stop(@PathVariable id: Long, @RequestParam(required = false) back: String?): String {
        service.stopRepeating(id)
        return redirect(back)
    }

    @PostMapping("/recurrences/{id}/delete")
    fun deleteRecurrence(@PathVariable id: Long, @RequestParam(required = false) back: String?): String {
        subgoals.deleteRecurrence(id)
        return redirect(back)
    }
}

@Controller
@RequestMapping("/categories")
class CategoryController(private val service: GoalService, private val goals: GoalRepository) {
    @GetMapping
    fun list(model: Model): String {
        model.addAttribute("categories", goals.categories())
        model.addAttribute("colors", Category.COLORS)
        return "categories"
    }

    @PostMapping
    fun add(@RequestParam name: String, @RequestParam color: String): String {
        service.saveCategory(null, name, color)
        return "redirect:/categories"
    }

    @PostMapping("/{id}")
    fun update(@PathVariable id: Long, @RequestParam name: String, @RequestParam color: String): String {
        service.saveCategory(id, name, color)
        return "redirect:/categories"
    }

    @PostMapping("/{id}/delete")
    fun delete(@PathVariable id: Long): String {
        service.deleteCategory(id)
        return "redirect:/categories"
    }
}

@ControllerAdvice
class Errors {
    /** Small forms go back where they came from, with the reason on top. */
    @ExceptionHandler(InputError::class)
    fun inputError(e: InputError, request: HttpServletRequest, flash: RedirectAttributes): String {
        flash.addFlashAttribute("error", e.message)
        return backToForm(request)
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun wrongType(e: MethodArgumentTypeMismatchException, request: HttpServletRequest, flash: RedirectAttributes): Any {
        if (request.method != "POST") return notFound()
        flash.addFlashAttribute("error", "\"${e.value}\" is not a valid ${e.name}.")
        return backToForm(request)
    }

    @ExceptionHandler(NotFound::class)
    fun notFound() = ModelAndView("not-found", emptyMap<String, Any>(), HttpStatus.NOT_FOUND)

    private fun backToForm(request: HttpServletRequest): String {
        val goalPath = Regex("^/goals/\\d+").find(request.requestURI)?.value
        val categories = "/categories".takeIf { request.requestURI.startsWith(it) }
        return redirect(request.getParameter("back") ?: goalPath ?: categories)
    }
}
