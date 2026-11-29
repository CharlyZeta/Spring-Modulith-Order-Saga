/**
 * Order view module - CQRS read side.
 *
 * <p>Builds a denormalised projection of each order in MongoDB from the domain events and serves it
 * through its own endpoint. The write side (orders/inventory, PostgreSQL) never reads from here.</p>
 *
 * <p>Consumed Events:</p>
 * <ul>
 *   <li>{@link com.showcase.ordersystem.shared.OrderCreatedEvent}</li>
 *   <li>{@link com.showcase.ordersystem.shared.InventoryReservedEvent}</li>
 *   <li>{@link com.showcase.ordersystem.shared.OrderCompletedEvent}</li>
 *   <li>{@link com.showcase.ordersystem.shared.OrderCancelledEvent}</li>
 * </ul>
 *
 * <p>Events can arrive duplicated (at-least-once) and out of order (listeners run asynchronously),
 * so every update is an idempotent upsert and the current status is derived from the timeline.</p>
 */
@org.springframework.modulith.ApplicationModule
package com.showcase.ordersystem.orderview;
