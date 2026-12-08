# O app não usa reflexão nem serialização por nome de classe: as regras padrão do
# AGP + as regras consumidas pelas bibliotecas (core-ktx, recyclerview, coroutines)
# bastam. org.json vem da plataforma e não é empacotado.
#
# Se algum dia voltar a haver reflexão (ex.: APIs @hide), adicione aqui o keep
# específico em vez de desligar a minificação inteira.

# Mantém nomes de métodos de enum usados no JSON dos scripts (StepType.valueOf).
-keepclassmembers enum br.com.tapflow.core.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
