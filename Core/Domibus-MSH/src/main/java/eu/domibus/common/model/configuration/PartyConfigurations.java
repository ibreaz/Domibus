
package eu.domibus.common.model.configuration;

import javax.xml.bind.annotation.*;
import java.util.ArrayList;
import java.util.List;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "", propOrder = "partyConfigurations")
public class PartyConfigurations {

    @XmlElement(name = "configuration", required = true)
    protected List<PartyConfiguration> partyConfigurations;

    public List<PartyConfiguration> getConfigurations() {
        if (this.partyConfigurations == null) {
            this.partyConfigurations = new ArrayList<>();
        }
        return this.partyConfigurations;
    }

    public void setPartyConfigurations(List<PartyConfiguration> partyConfigurations) {
        this.partyConfigurations = partyConfigurations;
    }

    public void init(final Configuration configuration) {
        for (final PartyConfiguration partyConfiguration : this.getConfigurations()) {
            partyConfiguration.init(configuration);
        }

    }

}
