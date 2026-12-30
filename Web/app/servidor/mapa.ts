/**
 * O link que abre um endereço no mapa do aparelho: Apple Maps nos aparelhos da Apple, como no app do iPhone; nos outros,
 * o Google Maps, para onde o app Android vai quando o aparelho não tem app de mapas. Leva só o endereço.
 */
export function linkDoMapa(endereco: string, agente: string): string {
  const consulta = encodeURIComponent(endereco.trim());
  return /iPhone|iPad|iPod|Macintosh/.test(agente) ? `https://maps.apple.com/?q=${consulta}` : `https://www.google.com/maps/search/?api=1&query=${consulta}`;
}
