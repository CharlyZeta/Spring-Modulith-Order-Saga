/**
 * Notifications module - Delivers events and updates to external systems.
 * 
 * <p>Consumed Events:</p>
 * <ul>
 *   <li>{@link com.showcase.ordersystem.shared.OrderCompletedEvent} - From orders module</li>
 * </ul>
 *
 * <p>Outbound: {@link com.showcase.ordersystem.notifications.NotificationMessage} through the
 * {@code NotificationSender} port, with one adapter per broker (RabbitMQ by default, Kafka with the "kafka" profile).</p>
 */
@org.springframework.modulith.ApplicationModule
package com.showcase.ordersystem.notifications;