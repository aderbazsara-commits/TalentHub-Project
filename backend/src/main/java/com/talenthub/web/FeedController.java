package com.talenthub.web;

import com.talenthub.model.Offer;
import com.talenthub.model.OfferRepository;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

/** Flux des offres publiées, pour les sites d'emploi. */
@RestController
@RequestMapping("/api/v1/feed")
public class FeedController {
    private final OfferRepository offers;

    public FeedController(OfferRepository offers) { this.offers = offers; }

    @GetMapping(value = "/offers.json", produces = "application/json")
    List<Offer> json() {
        return offers.findByStatusOrderByIdDesc("publiée").stream()
            .filter(o -> o.getClosesOn() == null || !o.getClosesOn().isBefore(LocalDate.now()))
            .toList();
    }

    @GetMapping(value = "/offers.xml", produces = "application/xml;charset=UTF-8")
    String xml() {
        var out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><offers>");
        for (Offer o : json()) {
            out.append("<offer id=\"").append(o.getId()).append("\"><title>").append(escape(o.getTitle()))
               .append("</title><description>").append(escape(o.getDescription()))
               .append("</description><location>").append(escape(o.getLocation()))
               .append("</location><contract>").append(escape(o.getContract())).append("</contract></offer>");
        }
        return out.append("</offers>").toString();
    }

    private static String escape(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
