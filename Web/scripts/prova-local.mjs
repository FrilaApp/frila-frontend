// O Wrangler filtra o .dev.vars por secrets.required, inclusive ao montar o preview.
/** @param {{ vars?: Record<string, unknown>, secrets?: { required?: string[] } }} worker */
export function configurarProvaLocal(worker) {
  if (process.env.FRILA_PROVA_LOCAL !== "1" || worker.vars?.AMBIENTE !== "dev") return;
  worker.secrets?.required?.push("IP_VISITANTE_HMAC", "EMAILS_DE_DEMONSTRACAO");
}
