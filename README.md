# Impostos da Vila (etapa 1) - NeoForge 1.21.1

## Compilar (Windows)
1. Instale o JDK 21.
2. Abra o terminal nesta pasta e rode: gradlew.bat build
   (a primeira vez baixa bastante coisa e demora)
3. O mod sai em build\libs. Copie o .jar para a pasta mods.

Para testar direto, sem instalar: gradlew.bat runClient

## Testar
1. Agachado, clique num villager segurando um bloco de esmeralda: ele vira o chefe.
2. Clique no chefe para abrir o menu.
3. Negocie com um villager da vila: parte do valor vai para o cofre.
4. Passe um dia (/time add 24000) e espere 5 segundos: o imposto por cabeça é cobrado.

## Provisório
- Nomear o chefe com bloco de esmeralda (depois vira a luta contra os golems).
- Villagers com profissão ganham 2 esmeraldas por dia (depois vem da produção).
- Fome, revolta e golems ainda não existem.
