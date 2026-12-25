# Web: foto de perfil e sair da equipe (19/12/2026)

Build de produção no Miniflare com um Supabase de mentira (nomes e imagens sintéticos, nenhuma pessoa), aberto no WebKit
do portal do Maestri em 390 px e 1280 px. O seletor de arquivo do portal não abre: o arquivo foi posto no campo por
`DataTransfer`; canvas, envio e Worker são os reais.

| Tela | Print |
|---|---|
| Sair da equipe, confirmação (390) | `equipe-confirmar-390.png` |
| Sair da equipe, depois (390) | `equipe-saiu-390.png` |
| Sair da equipe (1280) | `equipe-1280.png` |
| Arquivo que não é imagem (390) | `foto-nao-e-imagem-390.png` |
| Foto enviada, em análise (390) | `foto-em-analise-390.png` |
| Foto publicada e confirmação de remover (390) | `foto-remover-390.png` |
| Sem `FOTO_ENVIAR`, como no Prod (390) | `foto-sem-a-chave-390.png` |
| Foto publicada (1280) | `foto-1280.png` |

O que o Worker recebeu:

- PNG transparente 600×600: JPEG 600×600, sem Exif.
- JPEG 4000×3000 com um bloco Exif e um "GPS" falso: JPEG 1600×1200, sem Exif e sem o "GPS".
- O JPEG cru do canvas no WebKit **traz Exif**; sem a limpeza no navegador, o Safari teria todo envio recusado.
