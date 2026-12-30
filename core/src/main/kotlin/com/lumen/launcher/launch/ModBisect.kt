package com.lumen.launcher.launch

/**
 * Мастер поиска виновника мода бинарным поиском.
 *
 * Идея: сначала проверить сборку без подозреваемых модов (если игра падает и без них, виноват
 * не мод), затем отключать половину подозреваемых, запускать игру и спрашивать «проблема ещё
 * есть?». Каждый ответ сужает множество вдвое; последний шаг включает единственного кандидата
 * и подтверждает его.
 *
 * Зависимости замыкаются: если мод включён, его обязательные библиотеки тоже включены, иначе
 * игра падает по другой причине и поиск сбивается. Состояние чистое и целиком выводится из
 * ответов, поэтому его можно сохранить в SQLite и продолжить после перезапуска.
 */
object ModBisect {

    /** Один запуск, который пользователь оценил. */
    data class Answer(
        /** Что было включено в этот запуск. */
        val enabled: Set<String>,
        /** Была ли проблема в этом запуске. */
        val problem: Boolean,
        /** Подозреваемые до ответа — чтобы «назад» мог их восстановить. */
        val beforeSuspects: List<String>?,
        /** Флаг baseline до ответа. */
        val beforeBaseline: Boolean?,
        /** Был ли это подтверждающий запуск единственного кандидата. */
        val confirming: Boolean = false,
    )

    /** Состояние мастера. */
    data class Session(
        val candidates: List<String> = emptyList(),
        val kept: Set<String> = emptySet(),
        val dependencies: Map<String, Set<String>> = emptyMap(),
        /** Текущее суженное множество подозреваемых; `null` — ещё не сужено. */
        val suspects: List<String>? = null,
        /** `null` — baseline не проверен; `true` — проблема воспроизводится и без модов. */
        val baseline: Boolean? = null,
        val answers: List<Answer> = emptyList(),
    )

    /** Что делать дальше. */
    sealed interface Step {
        data class Test(val enabled: Set<String>, val suspectsLeft: Int) : Step
        data class Found(val fileName: String) : Step
        data object NotReproduced : Step
        data object Inconsistent : Step
    }

    /**
     * Замыкание множества по зависимостям внутри [all].
     *
     * Возвращает сами ключи плюс всё, что они тянут, но только если зависимость тоже входит в
     * [all]: зависимость вне сборки не включается, иначе мастер включил бы мод, которого нет.
     */
    fun closure(keys: Collection<String>, dependencies: Map<String, Set<String>>, all: Set<String>): Set<String> {
        val result = LinkedHashSet(keys.filter(all::contains))
        val queue = ArrayDeque(result)
        while (queue.isNotEmpty()) {
            val key = queue.removeFirst()
            dependencies[key].orEmpty().forEach { dependency ->
                if (dependency in all && result.add(dependency)) queue.addLast(dependency)
            }
        }
        return result
    }

    private fun Session.enabledTotally(): Set<String> =
        closure(kept, dependencies, candidates.toSet())

    private fun Session.initialSuspects(): List<String> {
        val enabled = enabledTotally()
        return candidates.distinct().filterNot(enabled::contains)
    }

    private fun Session.currentSuspects(): List<String> = suspects ?: initialSuspects()

    /** Следующий шаг мастера. */
    fun nextStep(session: Session): Step {
        val enabledTotally = session.enabledTotally()

        if (session.baseline == null) {
            return Step.Test(enabledTotally, session.currentSuspects().size)
        }
        if (session.baseline) return Step.NotReproduced

        val suspects = session.currentSuspects()
        if (suspects.isEmpty()) return Step.NotReproduced
        if (suspects.size == 1) {
            if (session.answers.lastOrNull()?.confirming == true) return Step.Found(suspects[0])
            val only = closure(suspects, session.dependencies, session.candidates.toSet())
            return Step.Test(enabledTotally + only, 1)
        }
        val middle = suspects.take((suspects.size + 1) / 2)
        val enabled = enabledTotally + closure(middle, session.dependencies, session.candidates.toSet())
        return Step.Test(enabled, suspects.size)
    }

    /** Применить ответ пользователя; вне шага проверки состояние не меняется. */
    fun answer(session: Session, problem: Boolean): Session {
        val step = nextStep(session) as? Step.Test ?: return session
        val beforeSuspects = session.suspects
        val beforeBaseline = session.baseline
        val suspects = session.currentSuspects()

        val update = when {
            session.baseline == null ->
                session.copy(baseline = problem, suspects = suspects)
            suspects.size <= 1 ->
                session.copy(
                    suspects = if (problem) suspects else emptyList(),
                )
            else -> {
                val middle = suspects.take((suspects.size + 1) / 2)
                session.copy(suspects = if (problem) middle else suspects.drop(middle.size))
            }
        }
        val confirming = session.baseline != null && suspects.size == 1 && problem
        return update.copy(
            answers = update.answers + Answer(
                enabled = step.enabled,
                problem = problem,
                beforeSuspects = beforeSuspects,
                beforeBaseline = beforeBaseline,
                confirming = confirming,
            ),
        )
    }

    /** Отменить последний ответ — «назад» в мастере. */
    fun undo(session: Session): Session {
        val last = session.answers.lastOrNull() ?: return session
        return session.copy(
            suspects = last.beforeSuspects,
            baseline = last.beforeBaseline,
            answers = session.answers.dropLast(1),
        )
    }

    /** Файлы, которые должны быть включены в сборке для текущего шага. */
    fun enabledFor(step: Step, session: Session): Set<String> = when (step) {
        is Step.Test -> step.enabled
        is Step.Found -> session.candidates.toSet()
        else -> session.candidates.toSet()
    }
}