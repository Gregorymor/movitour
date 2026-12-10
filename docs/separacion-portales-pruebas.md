# Separación de portales — pruebas

Objetivos: cliente.moviturs.com (empresas), conductor.moviturs.com (conductores), www.moviturs.com (administración y despacho).

Fuentes existentes: empresas.html y conductores.html. Ambas comparten modos internos de administración y apuntan al mismo proyecto Supabase que la rama principal. No ejecutar pruebas con escrituras ni publicar hasta disponer de una configuración de backend de pruebas verificada.

Criterios de aceptación:
- Construir dos sitios independientes con sus recursos, identidad visual y manifiesto PWA correspondiente.
- Mantener cartera, liquidaciones y revisión administrativa en el portal central; no habilitar estos modos en los sitios externos.
- Validar autorización en servidor/RPC y RLS, no solamente ocultar botones o confiar en el subdominio.
- Configurar URLs de retorno de autenticación y recuperación de contraseña por portal en el backend de pruebas.
- Verificar aislamiento entre empresas, conductores y administración con cuentas sintéticas y pruebas negativas.
- Verificar Windows, macOS, iOS y Android, navegación, recuperación de contraseña y PWA.
- Configurar alojamiento independiente por dominio; si se utiliza GitHub Pages, cada sitio necesita su propio destino de publicación y dominio personalizado. Verificar DNS y HTTPS antes del lanzamiento.
- No modificar main, CNAME de producción, carreras, tarifas ni registros reales.

Estado: preparación; no desplegado.
