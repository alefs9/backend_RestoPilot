# Flujos del agente conversacional de RestoPilot

El router de Spring interpreta el turno, conserva el borrador y ejecuta las reglas y permisos de los servicios de negocio. Angular presenta las opciones y confirmaciones del mismo chat, tanto en texto como en voz. El historial conserva mensajes y tarjetas. Las acciones requieren una confirmación vigente vinculada al resumen mostrado.

## Base compartida

- Una tarea activa por chat. Las consultas intermedias conservan el borrador. «Sigamos» retoma el paso pendiente. Reemplazar una tarea requiere confirmación.
- Pedir solo datos que falten. Una corrección conserva los datos que el usuario no cambió y vuelve a validar los afectados.
- Las tarjetas y los mensajes admiten selección por clic, nombre o número cuando hay opciones. Los resúmenes anteriores quedan como referencia. Solo el vigente puede ejecutarse.
- El contexto del borrador caduca tras 30 minutos sin actividad de la tarea. El historial privado se conserva durante 90 días sin actividad. La voz y el texto comparten la transcripción y el borrador. El audio no se almacena.
- El asistente administrativo conserva el último rango de fechas aplicado a un reporte. «El mismo rango», «las mismas fechas» o «ese mismo período» reutilizan ese rango aunque cambie la métrica, y la respuesta muestra las fechas efectivas. Un rango explícito nuevo lo reemplaza; sin rango previo se piden las fechas. El contexto se aísla por conversación y restaurante, por lo que la voz y el texto deben enviar el mismo `conversacionId`.

## Cliente

### Buscar y escoger restaurante

Reutilizar el local activo si es compatible con la tarea. Si falta, buscar por nombre, tipo de comida o plato. Si la consulta es amplia, preguntar qué le provoca o qué local tiene en mente. Mostrar hasta cinco coincidencias con motivo, aceptar «el segundo», nombre o clic y conservar el criterio para «muéstrame más». Si hay varios nombres parecidos, pedir que elija. Si no hay resultados, ofrecer otra búsqueda o el listado general. Elegir guarda el local y retoma la tarea que motivó la búsqueda. Si solo exploraba, ofrecer carta o reserva. Cambiar de local vuelve a validar el borrador correspondiente.

**Tarjeta:** restaurantes con nombre, motivo y elección.

### Crear reserva

Reutilizar el restaurante activo o ayudar a escogerlo. Preguntar primero para cuántas personas y después qué día, si falta alguno de esos datos. Mostrar rangos y horas de inicio disponibles para el grupo. Si indicó una hora, validarla primero. Si pidió un período flexible, priorizar las opciones de ese tramo. Si el día está lleno, buscar primero la misma hora al día siguiente y preguntar qué fecha prefiere. Si no indicó una hora, ofrecer las franjas del día siguiente. Mostrar restaurante, fecha, hora y personas antes de confirmar. Una reserva completa puede ir directo al resumen. Al confirmar, volver a validar el cupo. Si se ocupó, conservar los demás datos y volver a ofrecer horarios. Devolver número y estado.

**Tarjetas:** locales, horarios de reserva y resumen con Confirmar y Cambiar datos.

### Carta y recomendaciones

Usar el local activo y conservar la consulta al elegir uno. Mostrar categorías, platos disponibles, precios y motivos cuando se pidan recomendaciones. Resolver repreguntas como «¿Y el segundo qué lleva?» con el plato elegido. Avisar si falta información sobre ingredientes o alérgenos. «Agrégame dos» y Agregar al pedido pasan el plato y cantidad al carrito.

**Tarjeta:** carta y recomendaciones con opciones para consultar detalles y agregar.

### Armar y confirmar pedido

Buscar productos reales, aclarar nombres ambiguos y mantener un carrito por restaurante. Mostrar subtotal y aceptar cambios de cantidades o productos. Antes de reemplazar un carrito al cambiar de local, pedir confirmación. Para delivery, comprobar que el local haga entregas, confirmar dirección y verificar cobertura y envío antes de registrar. Mostrar productos, cantidades, dirección cuando aplique y total. Revalidar al confirmar y devolver número y estado.

**Tarjeta:** carrito y delivery.

### Repetir pedido

Recuperar el último pedido o uno por número. Volver a comprobar precios y disponibilidad. Resaltar productos agotados o precios nuevos y permitir elegir sustitutos. Combinar o reemplazar el carrito actual según la decisión del usuario. Pasar por la revisión y confirmación del pedido nuevo.

**Tarjeta:** carrito con cambios desde el pedido anterior.

### Consultar y cancelar pedido

Consultar el único pedido activo o listar los activos para elegir. Recordar el pedido para repreguntas y ofrecer Ver pedido. Antes de cancelar, mostrar número, restaurante, productos, cantidades, total y estado. Volver a validar si puede cancelarse al confirmar y explicar el resultado.

**Tarjeta:** seguimiento y resumen de cancelación.

### Consultar, mover o cancelar reserva

Si hay varias reservas próximas, pedir que elija. Para moverla, buscar disponibilidad nueva, conservar el contexto y resumir el cambio. Para cancelar, mostrar local, fecha, hora y personas antes de confirmar. Validar la operación y mostrar el resultado.

**Tarjeta:** seguimiento de la reserva y resumen del cambio.

## Dueño o administrador

### Cola de pedidos y gestión de estados

Listar pedidos pendientes del local activo y priorizar por tiempo de espera. Mostrar número, estado y antigüedad. Mantener el pedido elegido para repreguntas. Un número inequívoco permite ir directo al resumen. Para marcar uno o varios como listos, mostrar productos, estado actual y destino por pedido, y explicar exclusiones. Permitir editar la selección antes de una sola confirmación. Volver a validar cada transición, aplicar los cambios permitidos y devolver el resultado individual. Actualizar la cola.

**Tarjeta:** cola y selección individual o múltiple.

### Agenda, llegadas y atención

Mostrar las próximas reservas con hora, nombre, personas y estado. Elegir por número, hora o clic. Resumir y confirmar antes de registrar una llegada o completar la atención. Si la llegada ya se registró, mostrar hora y estado actual.

**Tarjeta:** agenda y detalle de reserva.

### Carta y disponibilidad de platos

Consultar agotados y proponer sustitutos disponibles con precio y motivo. Elegir platos por nombre o lista. Permitir pausar o reactivar uno o varios tras un resumen y una confirmación. Devolver el resultado por plato y respetar cambios que ya se aplicaron. Programar una reactivación queda para una etapa posterior.

**Tarjeta:** disponibilidad de carta, sustitutos y cambios seleccionados.

### Pagos pendientes

Filtrar pendientes por fecha o tipo, mostrar importes y consultar el detalle de pagos registrados. Registrar solo un pago ya recibido. Validar pedido, saldo, medio y monto antes de confirmar. Ante una diferencia, pedir revisión. Evitar duplicados y resumir cobros y pendientes por medio de pago. Cobros al cliente, pagos parciales y devoluciones quedan para otro flujo.

**Tarjeta:** pendientes, detalle y confirmación de pago recibido.

### Bloquear o reabrir horarios

Identificar local, fecha y tramo. Aplicar al restaurante por defecto y admitir mesa o zona si se identifica. Mostrar reservas existentes y qué tramo falta bloquear cuando hay cruces. Al confirmar, afectar solo reservas nuevas. Permitir listar bloqueos y reabrir un subtramo mostrando qué seguirá bloqueado. Los bloqueos recurrentes quedan para otra etapa.

**Tarjeta:** agenda con franjas y efecto del cambio.

### Resumen del turno

Reunir pedidos incompletos, reservas próximas, pagos y avisos pendientes del local. Cada registro tiene acceso al flujo correspondiente.

**Tarjeta:** resumen del turno con accesos a los casos.

### Comparar turnos y períodos

Mostrar períodos exactos, ventas, pedidos, reservas, ticket promedio y franjas de mayor demanda. Para turno en curso, comparar el mismo tramo de ambos días. Conservar filtros en repreguntas como «solo delivery» o «solo almuerzo». Desglosar diferencias por platos, canales o franjas cuando haya datos. Avisar si faltan registros y permitir abrir los registros detrás del resultado.

**Tarjeta:** comparación y detalle con filtros compartidos.

### Avisos operativos

Definir tipo, umbral y duración hasta fin de turno. Avisar una vez por regla y caso cuando un pedido se demore o una reserva cumpla el criterio configurado. Mostrar campana con contador en el panel, marca en cola o agenda y acceso desde el chat. Permitir consultar, ajustar y desactivar reglas. WhatsApp y correo quedan para otra etapa.

**Superficies:** campana del panel, marca en cola o agenda y consulta en chat.

## Orden de implementación

1. Base conversacional, búsqueda y elección de restaurante, y recorrido de reserva con tarjetas.
2. Carta, carrito, delivery, repetición y seguimiento de cliente.
3. Operación de dueño/admin, cola, agenda, carta y pagos.
4. Bloqueos, resumen del turno, comparaciones y avisos.

## Cobertura de pruebas locales

Las pruebas de navegador usaron Angular con viewport móvil, Spring y PostgreSQL
locales, con cuentas y datos de demostración. Cuando se probó voz se simularon
las interfaces de reconocimiento y síntesis del navegador.

| Flujo | Comportamiento observado |
| --- | --- |
| Base compartida | El historial devuelve las tarjetas y rechaza el acceso de otra cuenta. La API también rechazó abrir o confirmar un borrador del dueño desde otro restaurante y desde otro usuario del mismo local. «Sigamos» recupera el formulario o el resumen vigente de delivery. Cambiar de local conserva los carritos e invalida la confirmación del anterior. |
| Búsqueda | Se buscaron locales por nombre, plato y tipo de comida. «Mostrar más» recuperó coincidencias nuevas. La tarjeta mantuvo el restaurante activo hasta elegir otro. |
| Reserva y seguimiento | Se creó, reprogramó y canceló una reserva desde el navegador. Se comprobó la elección por franja, la sugerencia del mismo horario al día siguiente y la recuperación tras perder disponibilidad. |
| Carta | Pedir la carta sin restaurante permitió elegir uno y ver los platos en el mismo turno. «Agrégame dos» pidió aclaración con varias opciones y agregó dos unidades después de mostrar un plato inequívoco. |
| Pedido para recoger y delivery | El navegador mostró productos, cantidades, precio, dirección y envío cuando correspondía. El backend rechazó cobertura retirada y aplicó la tarifa al monto por cobrar. Se confirmó delivery por transcripción simulada. La dirección se conservó al corregir un distrito sin cobertura. |
| Repetición y cancelación | Se revisó y confirmó una cancelación. Al repetir se comprobaron precio actualizado, combinación con el carrito y selección de un sustituto. |
| Cola y pagos | El panel marcó dos pedidos listos con una sola confirmación y registró un pago. La API rechazó un importe distinto del saldo y repetir la confirmación no duplicó la operación. |
| Agenda y disponibilidad | Se registró una llegada, se completó una atención y se reactivó un plato desde sus tarjetas. |
| Bloqueos | Se bloqueó y reabrió un subtramo por zona mediante la API. Las pruebas de integración comprobaron que las reservas existentes se conservan y que las mesas de otra zona siguen ofrecidas. |
| Resumen y comparaciones | El resumen devolvió cola, agenda, cobros y avisos. En el navegador se abrieron un pedido y una reserva desde la comparación y se aplicó un filtro conservando las fechas. |
| Avisos | Una regla de demora generó un aviso para un caso de prueba. La campana mostró un aviso nuevo, lo presentó una sola vez y limpió el contador al abrirlo. También se ajustó el umbral de reservas próximas, se comprobó un aviso único y se verificó que la regla desactivada no emitiera otro aviso. |

Queda por comprobar el reconocimiento y la reproducción con micrófono y audio
reales, así como los recorridos con las cuentas y los datos del entorno
desplegado. Las migraciones 005 a 009 se aplicaron dos veces en un PostgreSQL
aislado. La aplicación de esas migraciones y la configuración de zonas y
cobertura de delivery en Supabase pertenecen al despliegue.

La compilación de publicación de Angular se verificó con
`RP_PUBLIC_ASSISTANT_API_URL=https://backend-restopilot.onrender.com/api/ia`.
La variable debe estar disponible durante la compilación de Vercel. Antes de
publicar el backend con `ddl-auto=validate`, aplicar las migraciones en orden.
Después de publicar y configurar las zonas y tarifas, comprobar el acceso
autenticado al historial y realizar una prueba por voz en el navegador.
