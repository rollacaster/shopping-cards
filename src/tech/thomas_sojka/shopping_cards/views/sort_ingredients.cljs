(ns tech.thomas-sojka.shopping-cards.views.sort-ingredients
  (:require ["react-beautiful-dnd" :as dnd]
            [clojure.string :as str]
            [re-frame.core :refer [dispatch dispatch-sync subscribe]]
            [reagent.core :as r]
            [tech.thomas-sojka.shopping-cards.specs :as specs]
            [tech.thomas-sojka.shopping-cards.sorting :as sorting]))

(defn recipe-names [recipes]
  (reduce (fn [by-id recipe]
            (reduce #(update %1 %2 (fnil conj []) (:recipe/name recipe))
                    by-id (set (keep :ingredient/id (:recipe/cooked-with recipe)))))
          {} recipes))

(defn- row [id label body index total move! saving?]
  (let [id (str id)]
    [:> dnd/Draggable {:draggableId id :index index :isDragDisabled saving?}
     (fn [^js provided ^js snapshot]
       (r/as-element
        [:li.order-row
         (assoc (js->clj (.-draggableProps provided) :keywordize-keys true)
                :ref (.-innerRef provided)
                :class (when (.-isDragging snapshot) "moving"))
         [:span.order-grip
          (assoc (js->clj (.-dragHandleProps provided) :keywordize-keys true)
                 :aria-label (str label " verschieben"))
          [:svg {:width 18 :height 24 :viewBox "0 0 18 24" :aria-hidden true}
           (for [x [6 12] y [6 12 18]]
             ^{:key (str x "-" y)} [:circle {:cx x :cy y :r 1.7 :fill "currentColor"}])]]
         [:span.order-number (inc index)]
         body
         (for [[offset arrow direction] [[-1 "↑" "oben"] [1 "↓" "unten"]]
               :let [target (+ index offset)]]
           ^{:key offset}
           [:button.order-step
            {:type "button" :disabled (or saving? (neg? target) (>= target total))
             :aria-label (str label " nach " direction)
             :on-click #(move! index target)} arrow])]))]))

(defn- ingredient-name [{:ingredient/keys [name category shop]} recipes]
  [:div.order-name
   [:strong name]
   [:small (some-> category cljs.core/name str/capitalize)
    (when (and shop (not= shop specs/default-shop))
      (str " · " (specs/shop-labels shop)))
    (when (seq recipes)
      [:span {:title (str/join ", " recipes)}
       (str " · " (count recipes) (if (= 1 (count recipes)) " Rezept" " Rezepte"))])]])

(defn- sortable-list [items render-row move!]
  [:> dnd/DragDropContext
   {:onDragEnd (fn [^js result]
                 (when-let [^js destination (.-destination result)]
                   (move! (.. result -source -index) (.-index destination))))}
   [:> dnd/Droppable {:droppableId "ingredients"}
    (fn [^js provided _]
      (r/as-element
       [:ul.order-list
        (assoc (js->clj (.-droppableProps provided) :keywordize-keys true)
               :ref (.-innerRef provided))
        (doall (map-indexed render-row items))
        (.-placeholder provided)]))]])

(defn- category-row [ingredient changes saving? edit! options labels]
  (let [{:ingredient/keys [id name category]} ingredient
        fields (changes id)
        chosen (or (:ingredient/category fields) (when (:ingredient/category-reviewed? ingredient) category))
        pantry? (specs/check-pantry? (merge ingredient fields))
        shop (or (:ingredient/shop fields) (specs/shop ingredient))]
    [:li.order-row.category-row {:class (when fields "selected")}
     [:div.order-name
      [:strong name]
      [:small (str "Bisher: " (or (labels category)
                                  (some-> category cljs.core/name str/capitalize)))]]
     [:select {:aria-label (str "Kategorie für " name)
               :disabled saving? :value (or (some-> chosen cljs.core/name) "")
               :on-change (fn [event]
                            (let [next (keyword "ingredient-category" (.. event -target -value))]
                              (edit! (assoc changes id (merge fields
                                                              (assoc (sorting/category-fields ingredient next)
                                                                     :ingredient/check-pantry? pantry?))))))}
      [:option {:value "" :disabled true} "Kategorie wählen …"]
      (for [[key label] options]
        ^{:key key} [:option {:value (cljs.core/name key)} label])
      (when (and category (not (labels category)))
        [:option {:value (cljs.core/name category)} (str/capitalize (cljs.core/name category))])]
     (when category
       [:button.category-confirm
        {:type "button" :disabled saving?
         :aria-pressed (= chosen category)
         :aria-label (str "Kategorie ist okay für " name)
         :on-click #(edit! (assoc changes id (merge fields
                                                    (assoc (sorting/category-fields ingredient category)
                                                           :ingredient/check-pantry? pantry?))))}
        "Kategorie ist okay"])
     [:select.shop-select
      {:aria-label (str "Laden für " name)
       :disabled saving? :value shop
       :on-change (fn [event]
                    (edit! (sorting/set-shop-change changes ingredient (.. event -target -value))))}
      (for [[key label] specs/shops]
        ^{:key key} [:option {:value key} label])]
     [:label.pantry-check
      [:input.order-check {:type "checkbox" :checked pantry? :disabled (or saving? (nil? chosen))
                           :on-change #(edit! (assoc changes id
                                                    (merge fields
                                                           (assoc (sorting/category-fields ingredient chosen)
                                                                  :ingredient/check-pantry? (.. % -target -checked)))))}]
      "Vorräte prüfen"]]))

(defn- review [ingredients changes saving? edit! show-reviewed? options]
  (let [labels (into {} options)
        pending (remove :ingredient/category-reviewed? ingredients)
        matching (filter #(and (labels (:ingredient/category %))
                               (not (changes (:ingredient/id %)))) pending)
        visible (if @show-reviewed? (filter :ingredient/category-reviewed? ingredients) pending)]
    [:<>
     [:div.order-sections
      [:button {:on-click #(swap! show-reviewed? not)}
       (if @show-reviewed? (str "Offen (" (count pending) ")")
           (str "Geprüfte anzeigen (" (- (count ingredients) (count pending)) ")"))]
      (when (and (not @show-reviewed?) (seq matching))
        [:button {:disabled saving?
                  :on-click #(edit! (into changes (for [{:ingredient/keys [id category] :as item} matching]
                                                   [id (merge (changes id) (sorting/category-fields item category))])))}
         (str (count matching) " passende übernehmen")])]
     (if (seq visible)
       [:ul.order-list
        (for [item (sort-by :ingredient/name visible)]
          ^{:key (:ingredient/id item)} [category-row item changes saving? edit! options labels])]
       [:p (if @show-reviewed? "Noch keine Kategorien gespeichert." "Alle Zutaten geprüft.")])]))

(defn- locations [ingredients changes saving? edit! show-assigned? options]
  (let [assigned (filter :ingredient/kitchen-location ingredients)
        pending (remove :ingredient/kitchen-location ingredients)
        visible (if @show-assigned? assigned pending)]
    [:<>
     [:div.order-sections
      [:button {:on-click #(swap! show-assigned? not)}
       (if @show-assigned? (str "Ohne Ort (" (count pending) ")")
           (str "Zugeordnete anzeigen (" (count assigned) ")"))]]
     (if (seq visible)
       [:ul.order-list
        (for [{:ingredient/keys [id name kitchen-location]} (sort-by :ingredient/name visible)
              :let [location (get-in changes [id :ingredient/kitchen-location] kitchen-location)]]
          ^{:key id}
          [:li.order-row.category-row {:class (when (changes id) "selected")}
           [:div.order-name [:strong name]]
           [:select {:aria-label (str "Küchenort für " name)
                     :value (or location "") :disabled saving?
                     :on-change (fn [event]
                                  (let [next (.. event -target -value)]
                                    (edit! (if (= next kitchen-location)
                                             (dissoc changes id)
                                             (assoc changes id {:ingredient/kitchen-location next})))))}
            [:option {:value "" :disabled true} "Ort wählen …"]
            (for [[key label] options]
              ^{:key key} [:option {:value key} label])]])]
       [:p (if @show-assigned? "Noch keine Orte gespeichert." "Alle Zutaten haben einen Ort.")])]))

(defn- group-editor [groups kitchen? saving? edit!]
  [:<>
   (let [move! #(edit! (sorting/reorder groups %1 %2))]
     [sortable-list groups
      (fn [idx [id label]]
        ^{:key id}
        [row id label
         [:input.group-name {:aria-label (str (if kitchen? "Ort " "Kategorie ") (inc idx))
                             :value label :disabled saving? :max-length 60
                             :auto-focus (str/blank? label)
                             :on-change #(edit! (assoc-in groups [idx 1] (.. % -target -value)))}]
         idx (count groups) move! saving?])
      move!])
   [:button.group-add
    {:type "button" :disabled saving?
     :on-click (fn []
                 (let [id (str "custom-" (random-uuid))]
                   (edit! (conj groups [(if kitchen? id (keyword "ingredient-category" id)) ""]))))}
    (if kitchen? "+ Ort hinzufügen" "+ Kategorie hinzufügen")]])

(defn- valid-groups? [groups]
  (let [labels (map (comp str/lower-case str/trim second) groups)]
    (and (not-any? str/blank? labels) (apply distinct? labels))))

(defn- editor [mode ingredients active sections show-reviewed? show-assigned?]
  (let [locations? (= mode "locations")
        kitchen? (or locations? (#{"kitchen" "kitchen-groups"} mode))
        review? (or locations? (= mode "categories"))
        group-editor? (str/ends-with? mode "-groups")
        base-mode (if kitchen? "kitchen" "penny")
        options @(subscribe [:orders/options base-mode])
        saved (cond group-editor? options
                    (not review?) @(subscribe [:orders/ids mode]))
        draft @(subscribe [:orders/draft mode])
        drafts @(subscribe [:orders/drafts])
        result @(subscribe [:orders/result mode])
        saving? (= :saving result)
        by-id (into {} (map (juxt :ingredient/id identity) ingredients))
        ordered (cond group-editor? (or draft saved)
                      (and draft (not review?)) (sorting/ordered-ids mode draft ingredients options)
                      :else saved)
        groups (when-not (or review? group-editor?)
                 (group-by #(sorting/group-key mode (by-id %)) ordered))
        choices (concat options (filter #(contains? groups (first %)) sorting/legacy-categories))
        category (or (get @sections mode)
                     (some #(when (seq (get groups (first %))) (first %)) choices)
                     (ffirst choices))
        ids (get groups category [])
        dirty? (if review? (seq draft) (not= saved ordered))
        invalid? (and group-editor? (not (valid-groups? ordered)))
        recipes (recipe-names @(subscribe [:all-recipes]))
        edit! #(dispatch-sync [:orders/edit mode (when (and (seq %) (not= % saved)) %)])
        move! (fn [from to]
                (when (and (not saving?) (not= from to))
                  (let [next-ids (sorting/reorder-category ordered ids from to)]
                    (edit! (when (not= saved next-ids) next-ids)))))]
    [:<>
     [:div.order-toolbar
      [:div.order-actions
       [:div.order-tabs {:role "group" :aria-label "Reihenfolge"}
        (for [[key label] [["locations" "Küche"] ["categories" "Kategorien"] ["penny" "Sortieren"]]]
          ^{:key key}
          [:button {:type "button" :aria-pressed (case key "locations" kitchen? "penny" (or (= mode "penny") (= mode "penny-groups"))
                                       (= mode key))
                    :on-click #(reset! active key)}
           label (when (and (not= mode key) (get drafts key)) " •")])]
       [:button.order-save
        {:disabled (or saving? invalid? (not dirty?))
         :on-click #(dispatch (if review? [:categories/save mode] [:orders/save mode]))}
        (if saving? "Speichert …" "Speichern")]]
      (when (or kitchen? (not review?))
        [:div.order-sections.order-subtabs
         (for [[key label] (if kitchen?
                             [["locations" "Orte zuweisen"] ["kitchen" "Küche sortieren"]
                              ["kitchen-groups" "Orte ordnen"]]
                             [["penny" "Zutaten sortieren"] ["penny-groups" "Kategorien ordnen"]])]
           ^{:key key}
           [:button {:aria-pressed (= mode key) :on-click #(reset! active key)}
            label (when (and (not= mode key) (get drafts key)) " •")])])
      [:div.order-hint
       [:span (cond group-editor? (if kitchen? "Küche · Orte" "Einkauf · Kategorien")
                    locations? (str "Küche · " (count (remove :ingredient/kitchen-location ingredients))
                                    " ohne Ort · " (count draft) " ausgewählt")
                    review? (str "Einkauf · " (count (remove :ingredient/category-reviewed? ingredients))
                                 " offen · " (count draft) " ausgewählt")
                    kitchen? "Küche · Reihenfolge je Ort"
                    :else "Einkauf · Reihenfolge je Kategorie")]
       [:span {:role "status"}
        (cond
          saving? "Wird gespeichert …"
          (= result :error) "Fehler – erneut speichern"
          invalid? [:<> "Eindeutigen Namen eingeben · "
                    [:button.order-reset {:on-click #(edit! nil)} "Änderungen verwerfen"]]
          dirty? [:button.order-reset {:on-click #(edit! nil)} "Änderungen verwerfen"]
          (= result :saved) "Gespeichert ✓"
          group-editor? "Namen ändern, ziehen oder Pfeile nutzen"
          locations? "Ort wählen und speichern"
          review? "Kategorie wählen und speichern"
          :else "Ziehen oder Pfeile nutzen")]]
      (when-not (or review? group-editor?)
        [:div.order-sections
         [:select {:aria-label (if kitchen? "Ort anzeigen" "Kategorie anzeigen") :value (name category)
                   :on-change (fn [event]
                                (let [value (.. event -target -value)]
                                  (swap! sections assoc mode (if kitchen? value (keyword "ingredient-category" value)))))}
          (for [[key label] choices]
            ^{:key key} [:option {:value (name key)} (str label " (" (count (groups key)) ")")])]])]
     (cond
       group-editor? [group-editor ordered kitchen? saving? edit!]
       locations? [locations ingredients (or draft {}) saving? edit! show-assigned? options]
       review? [review ingredients (or draft {}) saving? edit! show-reviewed? options]
       (empty? ids) [:p (if kitchen? "Noch keine Zutaten an diesem Ort." "Noch keine Zutaten in dieser Kategorie.")]
       :else ^{:key (str mode category)} [sortable-list ids
                                           (fn [idx id]
                                             ^{:key id}
                                             [row id (:ingredient/name (by-id id))
                                              [ingredient-name (by-id id) (recipes id)]
                                              idx (count ids) move! saving?])
                                           move!])]))

(defn main []
  (let [active (r/atom "categories")
        sections (r/atom {})
        show-assigned? (r/atom false)
        show-reviewed? (r/atom false)]
    (fn []
      (let [status @(subscribe [:orders/status])
            ingredients @(subscribe [:ingredients])]
        [:section.order-editor
         (cond
           (or (= status :failed) (= ingredients :ERROR))
           [:p {:role "alert"} "Laden fehlgeschlagen. Bitte Seite neu laden."]
           (not= status :ready) [:p "Zutaten werden geladen …"]
           (empty? ingredients) [:p "Keine Zutaten vorhanden."]
           :else [editor @active ingredients active sections show-reviewed? show-assigned?])]))))
