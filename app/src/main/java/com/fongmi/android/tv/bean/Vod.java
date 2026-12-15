package com.fongmi.android.tv.bean;

import android.os.Parcel;
import android.os.Parcelable;
import android.text.Html;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.impl.Diffable;
import com.fongmi.android.tv.utils.Sniffer;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.Trans;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import org.simpleframework.xml.Element;
import org.simpleframework.xml.ElementList;
import org.simpleframework.xml.Path;
import org.simpleframework.xml.Root;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

@Root(strict = false)
public class Vod implements Parcelable, Diffable<Vod> {

    private static final String OLD_PIC_URL_1 = "https://fs-im-kefu.7moor-fs1.com/ly/4d2c3f00-7d4c-11e5-af15-41bf63ae4ea0/1720514148900/26838917450215.png";
    private static final String NEW_PIC_URL_1 = "https://fs-im-kefu.7moor-fs1.com/ly/4d2c3f00-7d4c-11e5-af15-41bf63ae4ea0/1743708586188/7476E62F-3D13-451B-B386-B7152694B002.png";
    private static final String OLD_PIC_URL_2 = "https://uchat.cn-bj.ufileos.com/rw_1ce85ffd-1540-4eb2-b724-6d29e4a0bc99_123.png";
    private static final String NEW_PIC_URL_2 = "https://fs-im-kefu.7moor-fs1.com/ly/4d2c3f00-7d4c-11e5-af15-41bf63ae4ea0/1743741743563/86043B79-CAE8-4408-BE6D-78DC9C7312B2.png";
    private static final String OLD_PIC_URL_3 = "https://fs-im-kefu.7moor-fs1.com/ly/4d2c3f00-7d4c-11e5-af15-41bf63ae4ea0/1740327617800/tyyun.png";
    private static final String OLD_PIC_URL_4 = "https://uchat.cn-bj.ufileos.com/rw_9dbccfb0-1174-4cfc-9bed-d16f1ebda76b_189.png";
    private static final String NEW_PIC_URL_3 = "https://fs-im-kefu.7moor-fs1.com/ly/4d2c3f00-7d4c-11e5-af15-41bf63ae4ea0/1743741742200/E0177078-7B17-4964-B409-36BA804A8DD6.png";
    private static final Pattern LEIJING_AVATAR_PATTERN = Pattern.compile("^https://(www\\.leijing1\\.com|www\\.leijing\\.xyz)/file/avatar/[^/]+/(null|[^/]+\\.(png|jpg|jpeg))$");

    @Element(name = "id", required = false)
    @SerializedName("vod_id")
    private String vodId;
    @Element(name = "name", required = false)
    @SerializedName("vod_name")
    private String vodName;
    @Element(name = "type", required = false)
    @SerializedName("type_name")
    private String typeName;
    @Element(name = "pic", required = false)
    @SerializedName("vod_pic")
    private String vodPic;
    @Element(name = "note", required = false)
    @SerializedName("vod_remarks")
    private String vodRemarks;
    @Element(name = "year", required = false)
    @SerializedName("vod_year")
    private String vodYear;
    @Element(name = "area", required = false)
    @SerializedName("vod_area")
    private String vodArea;
    @Element(name = "director", required = false)
    @SerializedName("vod_director")
    private String vodDirector;
    @Element(name = "actor", required = false)
    @SerializedName("vod_actor")
    private String vodActor;
    @Element(name = "des", required = false)
    @SerializedName("vod_content")
    private String vodContent;
    @Element(name = "certification", required = false)
    @SerializedName(value = "vod_certification", alternate = {"content_rating", "age_rating"})
    @JsonAdapter(ContentRatingAdapter.class)
    private String contentRating;
    private String backdrop;
    private String originalName;
    /** Rex 卡片副题用的流派串（最多 2 个中文流派，可为空）。 */
    private String genreText;
    @SerializedName("vod_play_from")
    private String vodPlayFrom;
    @SerializedName("vod_play_url")
    private String vodPlayUrl;
    @SerializedName("vod_play_id")
    private String vodPlayId;
    @SerializedName("vod_tag")
    private String vodTag;
    @SerializedName("action")
    private String action;
    @SerializedName("cate")
    private Cate cate;
    @SerializedName("style")
    private Style style;
    @SerializedName("land")
    private Integer land;
    @SerializedName("circle")
    private Integer circle;
    @SerializedName("ratio")
    private Float ratio;
    @Path("dl")
    @ElementList(entry = "dd", required = false, inline = true)
    private List<Flag> vodFlags;
    private Site site;
    private transient List<Vod> sourceCandidates;
    private transient volatile DisplayName displayName;

    private record DisplayName(String raw, String text) {}

    public Vod() {
    }

    protected Vod(Parcel in) {
        this.vodId = in.readString();
        this.vodName = in.readString();
        this.typeName = in.readString();
        this.vodPic = in.readString();
        this.vodRemarks = in.readString();
        this.vodYear = in.readString();
        this.vodArea = in.readString();
        this.vodDirector = in.readString();
        this.vodActor = in.readString();
        this.vodContent = in.readString();
        this.contentRating = in.readString();
        this.backdrop = in.readString();
        this.originalName = in.readString();
        this.genreText = in.readString();
        this.vodPlayFrom = in.readString();
        this.vodPlayUrl = in.readString();
        this.vodPlayId = in.readString();
        this.vodTag = in.readString();
        this.action = in.readString();
        this.land = (Integer) in.readValue(Integer.class.getClassLoader());
        this.circle = (Integer) in.readValue(Integer.class.getClassLoader());
        this.ratio = (Float) in.readValue(Float.class.getClassLoader());
        this.cate = in.readParcelable(Cate.class.getClassLoader());
        this.style = in.readParcelable(Style.class.getClassLoader());
        this.vodFlags = in.createTypedArrayList(Flag.CREATOR);
        this.site = in.readParcelable(Site.class.getClassLoader());
        this.sourceCandidates = in.createTypedArrayList(Vod.CREATOR);
    }

    public static Vod objectFrom(String str) {
        Vod vod = App.gson().fromJson(str, Vod.class);
        return vod == null ? new Vod() : vod.trans().setFlags();
    }

    public static List<Vod> arrayFrom(String str) {
        Type listType = TypeToken.getParameterized(List.class, Vod.class).getType();
        List<Vod> items = App.gson().fromJson(str, listType);
        return items == null ? Collections.emptyList() : items;
    }

    public String getId() {
        return TextUtils.isEmpty(vodId) ? "" : vodId.trim();
    }

    public String getOriginalName() { return originalName == null ? "" : originalName; }
    public void setOriginalName(String value) { originalName = value; }

    public void setId(String vodId) {
        this.vodId = vodId;
    }

    public String getName() {
        String raw = vodName;
        if (raw == null || raw.isEmpty()) return "";
        // Filtering and recycled cards share this item. Publish the original and parsed text together.
        DisplayName cached = displayName;
        if (cached != null && raw.equals(cached.raw())) return cached.text();
        CharSequence value = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY);
        String text = value == null ? raw.trim() : value.toString().trim();
        if (raw.equals(text)) text = raw;
        displayName = new DisplayName(raw, text);
        return text;
    }

    public void setName(String vodName) {
        this.vodName = vodName;
        displayName = null;
    }

    public String getTypeName() {
        return typeName == null || typeName.isEmpty() ? "" : typeName.trim();
    }

    public void setTypeName(String typeName) {
        this.typeName = typeName;
    }

    public String getPic() {
        return normalizePic(vodPic == null || vodPic.isEmpty() ? "" : vodPic.trim());
    }

    public void setPic(String vodPic) {
        this.vodPic = vodPic;
    }

    public String getRemarks() {
        return vodRemarks == null || vodRemarks.isEmpty() ? "" : vodRemarks.trim();
    }

    public void setRemarks(String vodRemarks) {
        this.vodRemarks = vodRemarks;
    }

    public String getYear() {
        return vodYear == null || vodYear.isEmpty() ? "" : vodYear.trim();
    }

    public void setYear(String vodYear) {
        this.vodYear = vodYear;
    }

    public String getArea() {
        return TextUtils.isEmpty(vodArea) ? "" : vodArea.trim();
    }

    public void setArea(String vodArea) {
        this.vodArea = vodArea;
    }

    public String getDirector() {
        return TextUtils.isEmpty(vodDirector) ? "" : vodDirector.trim();
    }

    public void setDirector(String vodDirector) {
        this.vodDirector = vodDirector;
    }

    public String getActor() {
        return TextUtils.isEmpty(vodActor) ? "" : vodActor.trim();
    }

    public void setActor(String vodActor) {
        this.vodActor = vodActor;
    }

    public String getContent() {
        return vodContent == null || vodContent.isEmpty() ? "" : Util.clean(vodContent);
    }

    public void setContent(String vodContent) {
        this.vodContent = vodContent;
    }

    /** Only an explicitly supplied content certification; never a review score. */
    public String getContentRating() {
        return contentRating == null ? "" : contentRating.trim();
    }

    public void setContentRating(String contentRating) {
        this.contentRating = contentRating;
    }

    public String getBackdrop() {
        return backdrop == null || backdrop.isEmpty() ? getPic() : backdrop.trim();
    }

    public void setBackdrop(String backdrop) {
        this.backdrop = backdrop;
    }

    public String getGenreText() {
        return genreText == null || genreText.isEmpty() ? "" : genreText.trim();
    }

    public void setGenreText(String genreText) {
        this.genreText = genreText;
    }

    public String getPlayFrom() {
        return TextUtils.isEmpty(vodPlayFrom) ? "" : vodPlayFrom;
    }

    public void setPlayFrom(String vodPlayFrom) {
        this.vodPlayFrom = vodPlayFrom;
    }

    public String getPlayUrl() {
        return TextUtils.isEmpty(vodPlayUrl) ? "" : vodPlayUrl;
    }

    public void setPlayUrl(String vodPlayUrl) {
        this.vodPlayUrl = vodPlayUrl;
    }

    public String getPlayId() {
        return vodPlayId == null ? "" : vodPlayId;
    }

    public void setPlayId(String vodPlayId) {
        this.vodPlayId = vodPlayId;
    }

    public String getTag() {
        return TextUtils.isEmpty(vodTag) ? "" : vodTag;
    }

    public String getAction() {
        return action == null ? "" : action;
    }

    public Cate getCate() {
        return cate;
    }

    public Style getStyle() {
        return style != null ? style : Style.get(getLand(), getCircle(), getRatio());
    }

    public int getLand() {
        return land == null ? 0 : land;
    }

    public int getCircle() {
        return circle == null ? 0 : circle;
    }

    public float getRatio() {
        return ratio == null ? 0 : ratio;
    }

    public List<Flag> getFlags() {
        return vodFlags = vodFlags == null ? new ArrayList<>() : vodFlags;
    }

    public void setFlags(List<Flag> vodFlags) {
        this.vodFlags = vodFlags;
    }

    public Site getSite() {
        return site;
    }

    public void setSite(Site site) {
        this.site = site;
    }

    public List<Vod> getSourceCandidates() {
        return sourceCandidates == null ? (sourceCandidates = new ArrayList<>()) : sourceCandidates;
    }

    public void setSourceCandidates(List<Vod> sourceCandidates) {
        this.sourceCandidates = sourceCandidates;
    }

    public List<Vod> getSourceOptions() {
        List<Vod> options = new ArrayList<>();
        options.add(this);
        options.addAll(getSourceCandidates());
        return options;
    }

    public int getSourceCount() {
        return 1 + getSourceCandidates().size();
    }

    public String getSourceSummary() {
        int count = getSourceCount();
        return count > 1 ? ResUtil.getString(R.string.source_available, count) : getRemarks();
    }

    public String getSiteName() {
        return getSite() == null ? "" : getSite().getName();
    }

    public String getSiteKey() {
        return getSite() == null ? "" : getSite().getKey();
    }

    public int getSiteVisible() {
        return getSite() == null ? View.GONE : View.VISIBLE;
    }

    public int getYearVisible() {
        return getSite() != null || getYear().length() < 4 ? View.GONE : View.VISIBLE;
    }

    public int getNameVisible() {
        return getName().isEmpty() ? View.GONE : View.VISIBLE;
    }

    public int getRemarkVisible() {
        return getSourceCount() > 1 || !getRemarks().isEmpty() ? View.VISIBLE : View.GONE;
    }

    public boolean isFolder() {
        return "folder".equals(getTag()) || getCate() != null;
    }

    public boolean isAction() {
        return !getAction().isEmpty();
    }

    public void checkPic(String pic) {
        if (getPic().isEmpty()) setPic(pic);
    }

    private String normalizePic(String pic) {
        if (TextUtils.isEmpty(pic)) return "";
        String result = pic.replace(OLD_PIC_URL_1, NEW_PIC_URL_1)
                .replace(OLD_PIC_URL_2, NEW_PIC_URL_2)
                .replace(OLD_PIC_URL_3, NEW_PIC_URL_3)
                .replace(OLD_PIC_URL_4, NEW_PIC_URL_3);
        return LEIJING_AVATAR_PATTERN.matcher(result).matches() ? NEW_PIC_URL_3 : result;
    }

    public void checkName(String name) {
        if (getName().isEmpty()) setName(name);
    }

    public Style getStyle(Style style) {
        return getStyle() != null ? getStyle() : style != null ? style : Style.rect();
    }

    public Vod setFlags() {
        String[] playUrls = getPlayUrl().split("\\$\\$\\$");
        String[] playFlags = getPlayFrom().split("\\$\\$\\$");
        if (!getFlags().isEmpty()) for (Flag item : getFlags()) item.setEpisodes(item.getUrls());
        else IntStream.range(0, playFlags.length).filter(i -> !playFlags[i].trim().isEmpty() && i < playUrls.length && !TextUtils.isEmpty(playUrls[i])).mapToObj(i -> Flag.create(playFlags[i].trim(), playUrls[i])).forEach(getFlags()::add);
        return this;
    }

    public Vod trans() {
        if (Trans.pass()) return this;
        setName(Trans.s2t(vodName));
        this.vodArea = Trans.s2t(vodArea);
        this.typeName = Trans.s2t(typeName);
        if (vodActor != null) this.vodActor = Sniffer.CLICKER.matcher(vodActor).find() ? vodActor : Trans.s2t(vodActor);
        if (vodRemarks != null) this.vodRemarks = Sniffer.CLICKER.matcher(vodRemarks).find() ? vodRemarks : Trans.s2t(vodRemarks);
        if (vodContent != null) this.vodContent = Sniffer.CLICKER.matcher(vodContent).find() ? vodContent : Trans.s2t(vodContent);
        if (vodDirector != null) this.vodDirector = Sniffer.CLICKER.matcher(vodDirector).find() ? vodDirector : Trans.s2t(vodDirector);
        return this;
    }

    @NonNull
    @Override
    public String toString() {
        return App.gson().toJson(this);
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof Vod it)) return false;
        return !getId().isEmpty() && !it.getId().isEmpty() ? Objects.equals(getId(), it.getId()) : Objects.equals(getName(), it.getName());
    }

    @Override
    public int hashCode() {
        return !getId().isEmpty() ? Objects.hash(getId()) : Objects.hash(getName());
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(this.vodId);
        dest.writeString(this.vodName);
        dest.writeString(this.typeName);
        dest.writeString(this.vodPic);
        dest.writeString(this.vodRemarks);
        dest.writeString(this.vodYear);
        dest.writeString(this.vodArea);
        dest.writeString(this.vodDirector);
        dest.writeString(this.vodActor);
        dest.writeString(this.vodContent);
        dest.writeString(this.contentRating);
        dest.writeString(this.backdrop);
        dest.writeString(this.originalName);
        dest.writeString(this.genreText);
        dest.writeString(this.vodPlayFrom);
        dest.writeString(this.vodPlayUrl);
        dest.writeString(this.vodPlayId);
        dest.writeString(this.vodTag);
        dest.writeString(this.action);
        dest.writeValue(this.land);
        dest.writeValue(this.circle);
        dest.writeValue(this.ratio);
        dest.writeParcelable(this.cate, flags);
        dest.writeParcelable(this.style, flags);
        dest.writeTypedList(this.vodFlags);
        dest.writeParcelable(this.site, flags);
        dest.writeTypedList(this.sourceCandidates);
    }

    @Override
    public boolean isSameItem(Vod other) {
        return equals(other);
    }

    @Override
    public boolean isSameContent(Vod other) {
        return getName().equals(other.getName()) && getPic().equals(other.getPic()) && getRemarks().equals(other.getRemarks()) && getPlayId().equals(other.getPlayId()) && Objects.equals(getSite(), other.getSite());
    }

    /** Home card diffing must not parse HTML descriptions or format nullable metadata. */
    public boolean isSameCardContent(Vod other) {
        return isSameContent(other) && Objects.equals(backdrop, other.backdrop)
                && Objects.equals(vodYear, other.vodYear) && Objects.equals(genreText, other.genreText)
                && Objects.equals(typeName, other.typeName) && Objects.equals(vodContent, other.vodContent);
    }

    public static final Creator<Vod> CREATOR = new Creator<>() {
        @Override
        public Vod createFromParcel(Parcel source) {
            return new Vod(source);
        }

        @Override
        public Vod[] newArray(int size) {
            return new Vod[size];
        }
    };

    /** Malformed optional metadata must not prevent loading the rest of the title. */
    public static final class ContentRatingAdapter implements JsonDeserializer<String> {
        @Override
        public String deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
            return json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()
                    ? json.getAsString() : null;
        }
    }
}
