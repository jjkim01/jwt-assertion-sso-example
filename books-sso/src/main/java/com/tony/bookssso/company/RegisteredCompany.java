package com.tony.bookssso.company;

import java.net.URI;

public record RegisteredCompany(String code, String issuer, URI jwksUri, URI issueUrl) {
}
