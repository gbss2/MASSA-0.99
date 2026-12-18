# Checagem de vulnerabilidades das dependências (M0-T05)

Checagem não executada: Error updating the NVD Data; the NVD returned a 403 or 404 error
(o ambiente onde a tarefa rodou não alcança services.nvd.nist.gov nem dependency-check.github.io,
e não havia chave da API do NVD).

Para rodar numa máquina com acesso à internet:

    ./mvnw -q org.owasp:dependency-check-maven:check -DfailBuildOnCVSS=11 -DnvdApiKey=<sua chave>

e copiar para este arquivo a tabela "dependência / CVE / severidade" de
`target/dependency-check-report.html`.
