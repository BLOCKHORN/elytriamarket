# 📜 Manual Técnico: FlanMarket v1.7.5
> El motor económico y de dopamina de FlanCraft.

Este documento detalla **todas** las funcionalidades programadas, configuradas y operativas en el ecosistema de BlockStreet.

---

## 🧠 1. Núcleo Económico (Automated Market Maker)
El plugin utiliza un modelo de **AMM** basado en pools de liquidez (`x * y = k`).
*   **Sincronización Total:** Cada 10 segundos, el plugin sincroniza los saldos de `CoinsEngine` con la tabla `monedas_actuales` de Supabase para reflejar la riqueza real en la web.
*   **Oráculo Web:** Los precios se recalculan y actualizan en la base de datos tras cada transacción (in-game o web).
*   **Gestión de Portfolio:** Se registra el **Precio Medio de Compra** de cada jugador para calcular el PnL (Ganancias/Pérdidas) en tiempo real.
*   **Fees de Mercado:** Se cobra una comisión por cada transacción que alimenta el Bote del Lobo y los dividendos de Diamante.

---

## 🏆 2. Sistema de Beneficios por "Holding"
Mantener activos en el portfolio otorga beneficios pasivos permanentes según el valor total de la inversión:
*   **Tier I: Accionista** (Portfolio > 300 ⛃): Otorga **Haste I** (Prisa Minera).
*   **Tier II: Inversor** (Portfolio > 1,500 ⛃): Otorga **Haste II**.
*   **Tier III: Magnate** (Portfolio > 5,000 ⛃): Otorga **Haste II + Luck** (Suerte).
*   *Los beneficios se actualizan automáticamente y se notifican al cambiar de nivel.*

---

## 🌍 3. Clima de Mercado (Tendencias Globales)
El sistema consulta la tendencia de las últimas 24h cada 15 minutos y aplica efectos a todo el servidor:
*   **🚀 BULL Market (Crecimiento >15%):**
    *   `randomTickSpeed` sube a 9 (cultivos y granjas x3 más rápidas).
    *   Activación de **AxBoosters** globales (Double XP y Double Drops).
*   **📉 BEAR Market (Caída >10%):**
    *   `randomTickSpeed` baja a 1 (recesión agrícola).
    *   Mobs +20% de daño (peligro en las calles).
    *   **Botín de Pánico:** 5% de probabilidad de que cualquier mob suelte Esmeraldas, Oro o Diamantes.
    *   **Compra el Dip:** Comisiones de compra reducidas al 50%.

---

## 🐻 4. Evento de Boss: El Oso Bajista (Fair Play)
Se dispara ante un colapso económico (DUMP <-15% o forzado por Admin).
*   **Participación Dual:** El sistema registra el daño infligido (DPS) y el **daño recibido (Tanking)**.
*   **Recompensa Equitativa:** Todos los que superen el 5% de actividad reciben el **mismo cofre épico** (protegido por UUID):
    *   100 XP, 32 Esmeraldas, 1 stack de Oro, 1 stack de Hierro, 12 Diamantes, 2 Lingotes de Netherite.
*   **Mecánicas de Raid:** El Oso tiene 4500 HP, invoca mini-esbirros al 75% y 25% de vida, y tiene ataques de área.
*   **Margen de Seguridad:** El comando `/boss` permite teletransportarse al área hasta 5 minutos después de su muerte.

---

## 🚀 5. Eventos de Influencer: PUMP
Ocurre con compras masivas que disparan el precio (>5% impacto).
*   **Lluvia de Riqueza:** Caen hasta 150 botellas de XP, stacks de lingotes y diamantes del cielo en un radio de 30 bloques.
*   **Teletransporte:** Anuncio clickable con offset de seguridad para evitar morir por lag al aparecer.
*   **Aura Visual:** El autor recibe partículas de Villager Happy y Totem durante **1 hora**.
*   **Anti-Self-Pickup:** El autor no puede recoger su propia lluvia (marcado por NBT).

---

## 🐺 6. El Lobo de BlockStreet
Evento competitivo semanal que se resuelve cada **Domingo a las 20:00 ES**.
*   **Criterio:** Ganador el jugador con mayor beneficio neto (Profit) de la semana.
*   **Premio:** Recibe el **50% de todas las comisiones** acumuladas por la bolsa en los últimos 7 días.
*   **Tag Especial:** Desbloquea el tag de Lobo mediante PlaceholderAPI.

---

## 💎 7. Bote de Diamante (Airdrop Horario)
Cada hora, el sistema puede repartir un bote de Coins acumulado.
*   **Probabilidad:** Basada en la cantidad de "Shares" de DIAMOND que tenga el jugador.
*   **Interés Compuesto:** Cuantos más diamantes holdeas, más papeletas tienes para ganar el airdrop de Coins.

---

## 🔥 8. La Forja de Netherite
Permite "quemar" (eliminar) lingotes de Netherite para:
1.  Reducir la oferta global y disparar el precio del activo.
2.  Obtener **Flanite** (puntos web) para canjear en la tienda o subir de nivel de cuenta.

---

## 💻 9. Integración Web (Órdenes en Tiempo Real)
El plugin procesa órdenes de compra/venta/quema realizadas desde la interfaz web:
*   **Whale Alerts:** Si una orden web supera los 5000 Coins, suena una alerta global in-game.
*   **Market News:** Las liquidaciones con ganancias o pérdidas masivas generan noticias en el chat global y en el feed de la web.

---
*Manual v1.7.5 - Documentación completa de todas las capas del sistema económico.*
