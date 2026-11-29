/**
 * Inventory module - Manages product stock and reservations.
 * 
 * <p>Published Events:</p>
 * <ul>
 *   <li>{@link com.showcase.ordersystem.shared.InventoryReservedEvent} - Emitted indicating if a reservation succeeded or failed</li>
 * </ul>
 * 
 * <p>Consumed Events:</p>
 * <ul>
 *   <li>{@link com.showcase.ordersystem.shared.OrderCreatedEvent} - Reserve stock</li>
 *   <li>{@link com.showcase.ordersystem.shared.OrderCompletedEvent} - Consume the reservation (sold)</li>
 *   <li>{@link com.showcase.ordersystem.shared.OrderCancelledEvent} - Release the reservation (compensation)</li>
 * </ul>
 */
@org.springframework.modulith.ApplicationModule
package com.showcase.ordersystem.inventory;