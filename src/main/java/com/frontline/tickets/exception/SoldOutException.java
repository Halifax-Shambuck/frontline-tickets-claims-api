package com.frontline.tickets.exception;

public class SoldOutException extends RuntimeException {

    public SoldOutException(Long ticketTypeId, int capacity) {
        super("Ticket type " + ticketTypeId + " is sold out (capacity " + capacity + ")");
    }
}
