(ns tech.thomas-sojka.shopping-cards.sorting
  (:require [clojure.string :as str]
            [tech.thomas-sojka.shopping-cards.specs :as specs]
            [clojure.spec.alpha :as s]
            [re-frame.core :refer [reg-event-db reg-event-fx reg-sub subscribe]]
            [tech.thomas-sojka.shopping-cards.ingredient-order :refer [orders]]))

(def collection-name "ingredient-orders")
(def modes #{"kitchen" "penny" "kitchen-groups" "penny-groups"})

(s/def ::mode modes)
(s/def ::ids (s/coll-of string? :kind vector? :distinct true :min-count 1))
(s/def ::labels (s/coll-of (s/and string? (complement str/blank?)) :kind vector?))
(s/def ::order
  (s/and (s/keys :req-un [::mode ::ids] :opt-un [::labels])
         #(or (nil? (:labels %)) (= (count (:ids %)) (count (:labels %))))))

(def legacy-categories
  (for [category (:penny-categories orders)
        :when (not (specs/category-labels category))]
    [category (str/capitalize (name category))]))

(defn group-options [mode {:keys [ids labels]}]
  (let [defaults (if (= mode "kitchen") specs/kitchen-locations specs/shop-categories)
        saved (mapv (fn [id label]
                      [(if (= mode "kitchen") id (keyword "ingredient-category" id)) label])
                    ids labels)
        known (set (map first saved))]
    (into saved (remove #(known (first %)) defaults))))

(defn group-key [mode ingredient]
  (if (= mode "kitchen")
    (:ingredient/kitchen-location ingredient)
    (:ingredient/category ingredient)))

(defn reorder [ids from to]
  (if (or (= from to) (not (contains? ids from)) (not (contains? ids to)))
    ids
    (let [remaining (into (subvec ids 0 from) (subvec ids (inc from)))]
      (into (conj (subvec remaining 0 to) (ids from)) (subvec remaining to)))))

(defn ordered-ids [mode saved ingredients & [options]]
  (let [rank (zipmap saved (range))
        group-rank (zipmap (map first (concat (or options (group-options mode nil)) legacy-categories))
                           (range))
        fallback (zipmap (if (= mode "kitchen") (:kitchen-categories orders) (:penny-categories orders))
                         (range))]
    (->> ingredients
         (sort-by (fn [{:ingredient/keys [id category name] :as ingredient}]
                    [(get group-rank (group-key mode ingredient) -1)
                     (get rank id -1) (get fallback category -1) name id]))
         (mapv :ingredient/id))))

(defn reorder-category [ids category-ids from to]
  (let [positions (zipmap category-ids (reorder category-ids from to))]
    (mapv #(get positions % %) ids)))

(reg-event-fx :orders/load
  (fn [{:keys [db]}]
    {:db (dissoc db :orders/status :orders/saved :orders/drafts :orders/result)
     :firestore/snapshot {:path collection-name
                          :on-success [:orders/loaded]
                          :on-failure [:orders/failed]}}))

(reg-event-db :orders/loaded
  (fn [db [_ docs]]
    (let [valid (filter #(s/valid? ::order %) docs)]
      (assoc db :orders/status :ready
             :orders/saved (into {} (map (juxt :mode identity) valid))))))

(reg-event-db :orders/failed
  (fn [db _] (assoc db :orders/status :failed)))

(reg-sub :orders/status (fn [db _] (:orders/status db)))
(reg-sub :orders/saved
  (fn [db [_ mode]]
    (get-in db [:orders/saved mode :ids] (get orders (keyword mode)))))

(reg-sub :orders/options
  (fn [db [_ mode]]
    (group-options mode (get-in db [:orders/saved (str mode "-groups")]))))

(reg-sub :orders/ids
  (fn [[_ mode]]
    [(subscribe [:orders/saved mode])
     (subscribe [:ingredients])
     (subscribe [:orders/options mode])])
  (fn [[saved ingredients groups] [_ mode]]
    (ordered-ids mode saved (when (sequential? ingredients) ingredients) groups)))

(reg-sub :orders/drafts (fn [db _] (:orders/drafts db)))
(reg-sub :orders/draft (fn [db [_ mode]] (get-in db [:orders/drafts mode])))
(reg-sub :orders/result (fn [db [_ mode]] (get-in db [:orders/result mode])))

(reg-event-db :orders/edit
  (fn [db [_ mode ids]]
    (-> db
        (assoc-in [:orders/drafts mode] ids)
        (assoc-in [:orders/result mode] nil))))

(defn save-effects [{:keys [db]} [_ mode]]
  (let [draft (get-in db [:orders/drafts mode])
        data (if (str/ends-with? mode "-groups")
               {:mode mode :ids (mapv (comp name first) draft)
                :labels (mapv (comp str/trim second) draft)}
               {:mode mode :ids draft})]
    (when (and (= :ready (:orders/status db))
               (not= :saving (get-in db [:orders/result mode]))
               (s/valid? ::order data))
      {:db (assoc-in db [:orders/result mode] :saving)
       :firestore/update-doc {:path collection-name :key mode :data data :spec ::order
                              :on-success [:orders/success mode data]
                              :on-failure [:orders/error mode]}})))

(reg-event-fx :orders/save save-effects)

(reg-event-db :orders/success
  (fn [db [_ mode data]]
    (-> db
        (assoc-in [:orders/saved mode] data)
        (update :orders/drafts dissoc mode)
        (assoc-in [:orders/result mode] :saved))))

(reg-event-db :orders/error
  (fn [db [_ mode _]] (assoc-in db [:orders/result mode] :error)))

(defn category-fields [ingredient category]
  {:ingredient/category category
   :ingredient/check-pantry? (specs/check-pantry? ingredient)})

(defn set-pantry-change [changes ingredient next-pantry?]
  (let [id (:ingredient/id ingredient)
        current (get changes id)
        ;; A changed category has its own default, so keep the choice explicit.
        next-fields (if (and (not (:ingredient/category current))
                             (= next-pantry? (specs/check-pantry? ingredient)))
                      (dissoc current :ingredient/check-pantry?)
                      (assoc (or current {}) :ingredient/check-pantry? next-pantry?))]
    (if (seq next-fields)
      (assoc changes id next-fields)
      (dissoc changes id))))

(defn set-shop-change [changes ingredient next-shop]
  (let [id (:ingredient/id ingredient)
        current (get changes id)
        next-fields (if (= next-shop (specs/shop ingredient))
                      (dissoc current :ingredient/shop)
                      (assoc (or current {}) :ingredient/shop next-shop))]
    (if (seq next-fields)
      (assoc changes id next-fields)
      (dissoc changes id))))

(defn save-categories [{:keys [db]} [_ mode]]
  (let [changes (get-in db [:orders/drafts mode])]
    (when (and (seq changes) (not= :saving (get-in db [:orders/result mode])))
      {:db (assoc-in db [:orders/result mode] :saving)
       :firestore/write-batch
       {:merges (mapv (fn [[id fields]]
                         ["ingredients" id
                          (cond-> fields
                            (:ingredient/category fields)
                            (update :ingredient/category #(str (namespace %) "/" (name %))))])
                       changes)
        :on-success [:categories/success mode changes]
        :on-failure [:orders/error mode]}})))

(reg-event-fx :categories/save save-categories)

(defn update-categories [db mode changes]
  (let [apply-fields #(merge % (changes (:ingredient/id %)))
        update-recipe #(update % :recipe/cooked-with (partial mapv apply-fields))]
    (-> db
        (update :ingredients (partial mapv apply-fields))
        (update :recipes (partial mapv update-recipe))
        (update :meals (partial mapv #(update % :recipe update-recipe)))
        (update :orders/drafts dissoc mode)
        (assoc-in [:orders/result mode] :saved))))

(reg-event-db :categories/success
  (fn [db [_ mode changes]] (update-categories db mode changes)))
