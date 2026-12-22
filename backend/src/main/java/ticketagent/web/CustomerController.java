package ticketagent.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ticketagent.application.TicketService;
import ticketagent.application.port.Shop;
import ticketagent.domain.Order;
import ticketagent.domain.Status;
import ticketagent.domain.Ticket;

/** The customer page. */
@RestController
@RequestMapping("/api")
class CustomerController {
    private static final int MAX_TEXT = 2000;

    record NewTicket(String email, String text) {}

    record Created(String id) {}

    /** The customer gets only the status and the reply, not internal reasoning, verdicts and drafts. */
    record CustomerView(Status status, String reply) {}

    record Demo(Map<String, List<String>> accounts, List<Shop.Example> examples) {}

    private final TicketService tickets;
    private final Shop shop;

    CustomerController(TicketService tickets, Shop shop) {
        this.tickets = tickets;
        this.shop = shop;
    }

    @GetMapping("/demo")
    Demo demo() {
        Map<String, List<String>> accounts = shop.orders().stream().collect(Collectors.groupingBy(
                Order::email,
                LinkedHashMap::new,
                Collectors.mapping(order -> order.id() + " " + order.product(), Collectors.toList())));
        return new Demo(accounts, shop.examples());
    }

    @PostMapping("/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    Created create(@RequestBody NewTicket ticket) {
        Limits.check(ticket.text(), MAX_TEXT);
        return new Created(tickets.submit(ticket.email(), ticket.text()).id());
    }

    @GetMapping("/tickets/{id}")
    CustomerView view(@PathVariable String id) {
        Ticket ticket = tickets.find(id);
        return new CustomerView(ticket.status(), ticket.reply());
    }
}
