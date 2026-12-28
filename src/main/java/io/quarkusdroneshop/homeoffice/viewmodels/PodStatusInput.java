package io.quarkusdroneshop.homeoffice.viewmodels;

import org.eclipse.microprofile.graphql.Input;

@Input("PodStatusInput")
public class PodStatusInput {
    public String name;
    /** a-cluster / b-cluster / c-cluster */
    public String cluster;
}
