package eu.domibus.web.rest.ro;

import java.util.List;

/**
 * @author G. Maier
 * @author Ionut Breaz
 * @since 5.2
 */
public class StoreListRO {
    private List<StoreEntryRO> trustStoreList;
    private boolean isReadOnly = false;
    private boolean isDownloadable = true;


    public List<StoreEntryRO> getTrustStoreList() {
        return trustStoreList;
    }

    public StoreListRO setTrustStoreList(List<StoreEntryRO> trustStoreList) {
        this.trustStoreList = trustStoreList;
        return this;
    }

    public boolean isReadOnly() {
        return isReadOnly;
    }

    public StoreListRO setReadOnly(boolean readOnly) {
        isReadOnly = readOnly;
        return this;
    }

    public boolean isDownloadable() {
        return isDownloadable;
    }

    public StoreListRO setDownloadable(boolean downloadable) {
        isDownloadable = downloadable;
        return this;
    }
}
