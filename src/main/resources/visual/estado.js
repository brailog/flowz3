/*
  estado.js: o estado da página, num objeto só (como um dicionário global num script Python).
  Os módulos leem e alteram os campos; quem altera chama a função que redesenha a parte afetada.
*/
export const estado = {
  apps: [],              // [{nome, pacote, grupo, tem_fontes, tem_analise, resumo}] de /api/apps
  app: null,             // nome do app escolhido
  painel: null,          // resposta de /api/app (arquivos, fluxos, grafo, gabarito)
  arquivo: null,         // classe do arquivo aberto no código
  fluxo: null,           // id do fluxo selecionado
  aparelho: null,        // serial do aparelho, ou null
  grupo: "apps",         // lista do topo: "apps" (apps de teste) ou "droidbench"
  temDroidbench: false,
  metrica: null,         // resposta de /api/droidbench (metricas.json), ou null
  erroMetrica: null,
  vista: "app",          // "app" (código + fluxos) ou "metrica" (janela do DroidBench)
  categoriaAberta: undefined, // categoria expandida na tabela (undefined = ainda não escolhida: abre a do foco)
  mostrarTodas: false,   // DroidBench: mostrar também as categorias em que o Z3 não mudou nada
  soDiferencas: false,   // filtro da tabela da métrica
};

/** O fluxo selecionado (objeto do painel), ou null. */
export const fluxoSelecionado = () => estado.painel?.fluxos.find((f) => f.id === estado.fluxo) || null;
