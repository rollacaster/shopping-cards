(ns tech.thomas-sojka.shopping-cards.shopping-items
  (:require [tech.thomas-sojka.shopping-cards.specs :as specs]
            [tech.thomas-sojka.shopping-cards.sorting]
            [clojure.string :as str]
            [re-frame.core :refer [inject-cofx reg-event-fx reg-sub]]
            [tech.thomas-sojka.shopping-cards.meal-plans :as meal-plans]
            [vimsical.re-frame.cofx.inject :as inject]))

(def firestore-path "shopping-items")

(reg-event-fx :shopping-item/deselect-ingredients
 (fn []
   {:app/push-state [:route/deselect-ingredients]
    :app/scroll-to [0 0]}))

(defn- sort-ingredients [sort-order ingredients]
  (let [sort-order-map (into {} (map-indexed (fn [idx id] [id idx]) sort-order))]
    (sort-by (fn [[id _]] (sort-order-map id)) ingredients)))

(defn- sort-shopping-items [sort-order ingredients]
  (let [sort-order-map (into {} (map-indexed (fn [idx id] [id idx]) sort-order))]
    (sort-by (fn [shopping-item]
               (sort-order-map (:shopping-item/ingredient-id shopping-item)))
             ingredients)))

(defn create-shopping-list [selected-items items]
  (->> items
       (filter (fn [[ingredient-id]] (selected-items ingredient-id)))
       (map (fn [[ingredient-id text]]
              {:shopping-item/ingredient-id ingredient-id
               :shopping-item/id (str (random-uuid))
               :shopping-item/content text
               :shopping-item/status :open
               :shopping-item/created-at (js/Date.)}))))

(defn create-effects [{:keys [db meals-without-shopping-list]} [_ {:keys [items selected-items]}]]
  (when-not (:app/loading db)
    {:db (assoc db :app/loading true)
     :firestore/write-batch
     {:sets (mapv (fn [item] [firestore-path (:shopping-item/id item) item])
                  (create-shopping-list selected-items items))
      :updates (mapv (fn [{:keys [id]}] [meal-plans/firestore-path id {:shopping-list true}])
                     meals-without-shopping-list)
      :on-success [:shopping-item/create-success]
      :on-failure [:shopping-item/create-failure]}}))

(reg-event-fx :shopping-item/create
  [(inject-cofx ::inject/sub [:meals-without-shopping-list])]
  create-effects)

(reg-event-fx :shopping-item/add
  (fn [_ [_ {:keys [ingredient-id content]}]]
    (let [new-id (str (random-uuid))]
      {:firestore/add-doc {:path firestore-path
                           :data {:shopping-item/id new-id
                                  :shopping-item/ingredient-id ingredient-id
                                  :shopping-item/content content
                                  :shopping-item/status :open
                                  :shopping-item/created-at (js/Date.)}
                           :key new-id
                           :spec :shopping-item/shopping-entry
                           :on-success [:shopping-item/add-success]
                           :on-failure [:shopping-item/add-failure]}})))

(reg-event-fx :shopping-item/add-success
 (fn []
   {:app/push-state [:route/shoppping-list]}))

(reg-event-fx :shopping-item/add-failure
  (fn [{:keys [db]}]
    {:db (assoc db :app/error "Fehler: Speichern fehlgeschlagen")
     :app/timeout {:id :app/error-removal
                   :event [:app/remove-error]
                   :time 2000}}))

(reg-event-fx :shopping-item/create-success
 (fn [{:keys [db]}]
   {:db (assoc db :app/loading false)
    :app/push-state [:route/shoppping-list]}))

(reg-event-fx :shopping-item/create-failure
  (fn [{:keys [db]}]
    {:db (assoc db :app/loading false :app/error "Fehler: Speichern fehlgeschlagen")
     :app/timeout {:id :app/error-removal
                   :event [:app/remove-error]
                   :time 2000}}))

(reg-event-fx :shopping-item/load
  (fn []
    {:firestore/snapshot {:path firestore-path
                          :on-success [:shopping-item/load-success]
                          :on-failure [:shopping-item/load-failure]}}))

(defn- ->shopping-entry [firestore-shopping-entry]
  (-> firestore-shopping-entry
      (update :shopping-item/status keyword)
      (update :shopping-item/created-at (fn [date] (.toDate date)))
      (update :shopping-item/amount (fn [amount] (or amount 1)))))

(reg-event-fx :shopping-item/load-success
  (fn [{:keys [db]} [_ data]]
    {:db (assoc db :shopping-entries (map ->shopping-entry data))}
    ;; FIXME: Why did I add this archive check here?
    #_(cond-> {:db (assoc db :shopping-entries (map ->shopping-entry data))}
      (empty? (:shopping-entries db)) (assoc :dispatch [:shopping-items/archive]))))

(reg-event-fx :shopping-item/load-failure
  (fn [{:keys [db]}]
    {:db
     (assoc db
            :app/error "Fehler: Essen nicht geladen."
            :shopping-cards [])
     :app/timeout {:id :app/error-removal
                   :event [:app/remove-error]
                   :time 2000}}))

(reg-event-fx :shopping-item/update
  (fn [_ [_ {:shopping-item/keys [id] :as entry}]]
    {:firestore/update-doc {:path firestore-path
                            :key id
                            :data entry
                            :spec :shopping-item/shopping-entry}}))



(defn- ingredient-text [cooked-with]
  (let [no-unit? (->> cooked-with
                      (map (fn [{:keys [cooked-with/unit]}] unit))
                      (every? nil?))
        amount-descs (map (fn [{:keys [cooked-with/amount-desc]}] amount-desc) cooked-with)
        amounts (map (fn [{:keys [cooked-with/amount]}] amount) cooked-with)
        no-amount? (every? nil? amount-descs)
        {:keys [:cooked-with/amount-desc]} (first cooked-with)
        {:keys [ingredient/name]} (first cooked-with)]
    (str/trim
     (cond no-amount? name
           (= (count cooked-with) 1) (str amount-desc " " name)
           (and no-unit? no-amount?) (str (float (reduce + amounts)) " " name)
           :else (str (count cooked-with)
                      " " name
                      " (" (str/join ", " amount-descs) ")")))))

(defn create-possible-shopping-items [sort-order meals-plans]
  (->> meals-plans
       (mapcat (comp :recipe/cooked-with :recipe))
       (filter specs/check-pantry?)
       (group-by :ingredient/id)
       (sort-ingredients sort-order)
       (map (fn [[ingredient-id ingredients]] [ingredient-id (ingredient-text ingredients)]))))

(reg-sub :shopping-item/possible-items
  :<- [:meals-without-shopping-list]
  :<- [:orders/ids "kitchen"]
  (fn [[meals order]] (create-possible-shopping-items order meals)))

(reg-sub :shopping-entries/raw
  (fn [db] (:shopping-entries db)))

(reg-sub :shopping-entries
  :<- [:shopping-entries/raw]
  :<- [:orders/ids "penny"]
  (fn [[entries order]]
    (->> entries
         (remove (fn [{:keys [shopping-item/status]}] (= status :archive)))
         (sort-shopping-items order))))

(defn group-by-shop [entries ingredients]
  (let [by-id (into {} (map (juxt :ingredient/id identity) ingredients))
        grouped (group-by #(specs/shop (get by-id (:shopping-item/ingredient-id %)))
                          entries)]
    (into []
          (keep (fn [[shop label]]
                  (when-let [items (seq (get grouped shop))]
                    {:shop shop
                     :label label
                     :items (vec items)})))
          specs/shops)))

(reg-sub :shopping-entries/grouped
  :<- [:shopping-entries]
  :<- [:ingredients]
  (fn [[entries ingredients]]
    (group-by-shop entries (when (sequential? ingredients) ingredients))))

(reg-sub :shopping-entries?
  :<- [:shopping-entries]
  (fn [shopping-entries]
    (seq shopping-entries)))
(reg-event-fx :shopping-items/increase-amount
              (fn [{{:keys [shopping-entries]} :db} [_ id]]
                {:firestore/update-doc {:path firestore-path
                                         :key id
                                         :data (update
                                                (some #(when (= id (:shopping-item/id %)) %) shopping-entries)
                                                :shopping-item/amount
                                                #(min 9 (inc %)))
                                         :spec :shopping-item/shopping-entry}}))
(reg-event-fx :shopping-items/decrease-amount
              (fn [{{:keys [shopping-entries]} :db} [_ id]]
                {:firestore/update-doc {:path firestore-path
                                         :key id
                                         :data (update
                                                (some #(when (= id (:shopping-item/id %)) %) shopping-entries)
                                                :shopping-item/amount
                                                #(max 1 (dec %)))
                                         :spec :shopping-item/shopping-entry}}))


(reg-event-fx :shopping-items/archive
  (fn [{{:keys [shopping-entries]} :db}]
    {:firestore/update-docs {:path firestore-path
                             :id :shopping-item/id
                             :data (->> shopping-entries
                                        (filter (fn [{:keys [shopping-item/status]}] (= status :done)))
                                        (map (fn [i] (assoc i :shopping-item/status :archive))))
                             :spec :shopping-item/shopping-entries}}))

;; All ingredients which are not already on the shopping-list
(reg-sub :shopping-item/possible-ingredients
  :<- [:ingredients]
  :<- [:shopping-entries]
  (fn [[ingredients shopping-entries]]
    (remove
     (fn [{:keys [ingredient/id]}]
       ((set (map :shopping-item/ingredient-id shopping-entries)) id))
     ingredients)))
