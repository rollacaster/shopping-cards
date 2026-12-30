(ns tech.thomas-sojka.shopping-cards.meal-plans
  (:require ["date-fns" :refer [addDays format startOfDay isAfter isEqual]]
            [re-frame.core :refer [reg-event-db reg-event-fx reg-sub]]
            [tech.thomas-sojka.shopping-cards.recipes :as recipe]))

(def firestore-path "meal-plans")

(defn- slot-id [{:keys [date type]}]
  (str (format date "yyyy-MM-dd") "-" (name type)))

(defn add-meal [{:keys [db]} [_ meal]]
  (let [slot (slot-id meal)]
    (when-not (or (contains? (:meal/pending db) slot)
                  (some #(= slot (slot-id %)) (:meals db)))
      {:db (update db :meal/pending (fnil conj #{}) slot)
       :firestore/add-doc {:path firestore-path
                           :key slot
                           :data (-> meal
                                     (assoc :id slot)
                                     (update :recipe dissoc :recipe/ingredients))
                           :on-success [:meal/add-success slot]
                           :on-failure [:meal/add-failure slot]
                           :spec :meal-plan/meal}})))

(reg-event-fx :meal/add add-meal)

(reg-event-fx :meal/add-success
  (fn [{:keys [db]} [_ slot]]
    {:db (update db :meal/pending disj slot)
     :app/push-state [:route/main]}))

(reg-event-fx :meal/add-failure
  (fn [{:keys [db]} [_ slot]]
    {:db (-> db
             (update :meal/pending disj slot)
             (assoc :app/error "Fehler: Speichern fehlgeschlagen"))
     :app/timeout {:id :app/error-removal
                   :event [:app/remove-error]
                   :time 2000}}))

(reg-event-fx :meal/remove
  (fn [_ [_ meal-plan-id]]
    {:app/push-state [:route/main]
     :firestore/remove-doc {:path firestore-path
                            :key meal-plan-id
                            :on-failure [:meal/remove-failure]}}))

(reg-event-fx :meal/remove-failure
  (fn [{:keys [db]}]
    {:db (assoc db :app/error "Fehler: Löschen fehlgeschlagen")
     :app/timeout {:id :app/error-removal
                   :event [:app/remove-error]
                   :time 2000}}))

(defn- meal-plans-loaded-for-today? [db today]
  (->> (:meals db)
       (map #(:date %))
       (some #(= today %))))

(reg-event-fx :meals/load
  (fn [{:keys [db]} [_ today ingredients]]
    (if (meal-plans-loaded-for-today? db today)
      {:db db}
      {:firestore/snapshot {:path firestore-path
                            :on-success [:meal/load-success ingredients]
                            :on-failure [:meal/load-failure]}})))

(defn- ->meal-plan [ingredients firestore-meal-plan]
  (-> firestore-meal-plan
      (update :date (fn [date] (.toDate date)))
      (update :type keyword)
      (update :recipe (partial recipe/->recipe ingredients))))

(reg-event-db :meal/load-success
  (fn [db [_ ingredients data]]
    (assoc db :meals (map (partial ->meal-plan ingredients) data))))

(reg-event-fx :meal/load-failure
  (fn [{:keys [db]}]
    {:db
     (assoc db
            :app/error "Fehler: Essen nicht geladen."
            :meals [])
     :app/timeout {:id :app/error-removal
                   :event [:app/remove-error]
                   :time 2000}}))

(reg-sub :meals
  (fn [db _]
    (:meals db)))

(defn group-meal-plans [meal-plans]
  (->> meal-plans
       (group-by :date)
       (map #(hash-map (first %) (->> (second %)
                                      (group-by :type)
                                      (map (fn [[type [recipe]]] (hash-map type recipe)))
                                      (apply merge))))
       (apply merge)))

(reg-sub :meal-plans/weekly
  :<- [:meals]
  :<- [:app/start-of-week]
  (fn [[meal-plans start-date]]
    (map
     (fn [day]
       (let [date (startOfDay (addDays start-date day))]
         [(get-in (group-meal-plans meal-plans)
                  [date :meal-type/lunch]
                  {:date date
                   :type :meal-type/lunch})
          (get-in (group-meal-plans meal-plans)
                  [date :meal-type/dinner]
                  {:date date
                   :type :meal-type/dinner})]))
     (range 4))))

(reg-sub :meals-without-shopping-list
  :<- [:meals]
  (fn [meals-plans]
    (filter
     (fn [{:keys [date shopping-list]}]
       (and
        (not shopping-list)
        (or (isAfter (startOfDay date) (startOfDay (js/Date.)))
            (isEqual (startOfDay date) (startOfDay (js/Date.))))))
     meals-plans)))

(reg-sub :meal/details
  :<- [:meals]
  (fn [meals [_ meal-id]]
    (some
     (fn [meal-plan] (when (= (:id meal-plan) meal-id) meal-plan))
     meals)))
