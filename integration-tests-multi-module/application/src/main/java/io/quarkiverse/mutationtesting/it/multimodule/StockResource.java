package io.quarkiverse.mutationtesting.it.multimodule;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

import io.quarkiverse.mutationtesting.it.library.Warehouse;

@Path("/stock")
public class StockResource {

    @Inject
    Warehouse warehouse;

    @GET
    @Path("/{product}")
    public int stock(@PathParam("product") String product) {
        return warehouse.stock(product);
    }
}
