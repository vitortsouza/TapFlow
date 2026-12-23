package br.com.tapflow.core

/**
 * Valida um script antes de executar ou testar: loops balanceados, subscripts
 * existentes e sem ciclo, e limite de aninhamento.
 */
object ScriptValidator {

    /** Devolve uma mensagem de erro legível, ou null se o script está válido. */
    fun validate(script: Script, resolve: (String) -> Script?): String? {
        if (script.steps.isEmpty()) return "Script sem passos"
        return validateSteps(script.steps, resolve, setOf(script.id), 0)
    }

    private fun validateSteps(
        steps: List<Step>,
        resolve: (String) -> Script?,
        chain: Set<String>,
        depth: Int
    ): String? {
        if (depth > MAX_DEPTH) return "Muitos níveis de scripts aninhados (máx. $MAX_DEPTH)"
        var loopDepth = 0
        for ((i, step) in steps.withIndex()) {
            when (step.type) {
                StepType.LOOP_START -> {
                    if (step.repeat < 1) return "Loop sem repetições no passo ${i + 1}"
                    loopDepth++
                }
                StepType.LOOP_END -> {
                    if (loopDepth == 0) return "Fim de loop sem início no passo ${i + 1}"
                    loopDepth--
                }
                StepType.RUN_SCRIPT -> {
                    val sub = resolve(step.scriptId)
                    if (sub == null || sub.steps.isEmpty()) {
                        return "Subscript não encontrado no passo ${i + 1}: use “Script: …” para escolher"
                    }
                    if (sub.id in chain) return "Ciclo de scripts: “${sub.name}” chama a si mesmo"
                    validateSteps(sub.steps, resolve, chain + sub.id, depth + 1)?.let { return it }
                }
                else -> Unit
            }
        }
        if (loopDepth != 0) return "Loop sem fim: adicione “Fim do loop”"
        return null
    }

    private const val MAX_DEPTH = 4
}
