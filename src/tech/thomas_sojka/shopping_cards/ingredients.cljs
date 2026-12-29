(ns tech.thomas-sojka.shopping-cards.ingredients
  (:require [clojure.string :as str]
            [re-frame.core :refer [reg-event-db reg-event-fx reg-sub]]))

(def firestore-path "ingredients")

(defn clean-name [s]
  (-> (or s "") (.normalize "NFC") str/trim (str/replace #"\s+" " ")))

(defn name-key [s]
  (let [k (str/lower-case (clean-name s))]
    (case k
      "erdbeere" "erdbeeren"
      k)))

(defn add-problem [{:keys [ingredients] :as db} value]
  (let [k (name-key value)]
    (cond
      (:ingredients/saving? db) "Wird gespeichert …"
      (= :ERROR ingredients) "Zutaten konnten nicht geladen werden."
      (not (:ingredients/ready? db)) "Zutaten werden geladen …"
      (str/blank? k) "Bitte einen Namen eingeben."
      (some #(= k (name-key (:ingredient/name %))) ingredients)
      "Diese Zutat gibt es bereits.")))

(reg-sub :ingredients/add-problem
  (fn [db [_ value]] (add-problem db value)))

(defn add-effects [{:keys [db]} [_ ingredient]]
  (when-not (add-problem db (:ingredient/name ingredient))
    (let [id (str (random-uuid))
          data (-> ingredient (assoc :ingredient/id id) (update :ingredient/name clean-name))]
      {:db (assoc db :ingredients/saving? true)
       :firestore/add-doc {:path firestore-path
                           :key id
                           :data data
                           :spec :ingredient/ingredient
                           :on-success [:ingredients/add-success data]
                           :on-failure [:ingredients/add-failure]}})))

(reg-event-fx :ingredients/add add-effects)

(reg-event-fx :ingredients/add-success
  (fn [{:keys [db]} [_ {:keys [ingredient/id ingredient/name]}]]
    {:db (dissoc db :ingredients/saving?)
     :app/push-state [:route/shoppping-list]
     :dispatch [:shopping-item/add {:ingredient-id id
                                    :content name}]}))

(reg-event-fx :ingredients/add-failure
  (fn [{:keys [db]}]
    {:db (assoc (dissoc db :ingredients/saving?) :app/error "Fehler: Speichern fehlgeschlagen")
     :app/timeout {:id :app/error-removal
                   :event [:app/remove-error]
                   :time 2000}}))

(reg-event-fx :ingredients/load
  (fn [{:keys [db]} [_ today]]
    {:db (dissoc db :ingredients/ready?)
     :firestore/snapshot {:path firestore-path
                          :on-success [:ingredients/load-success today]
                          :on-failure [:ingredients/load-failure]}}))

(defn ->ingredient [firestore-ingredient]
  (update firestore-ingredient :ingredient/category keyword))

(reg-event-fx :ingredients/load-success
  (fn [{:keys [db]} [_ now data]]
    (let [ingredients (map ->ingredient data)]
      {:db (assoc db :ingredients ingredients :ingredients/ready? true)
       :dispatch-n [[:recipes/load ingredients]
                    [:meals/load now ingredients]]})))

(reg-event-db :ingredients/load-failure
 (fn [db _]
   (assoc db :ingredients :ERROR)))

(reg-sub :ingredients
  (fn [db]
    (:ingredients db)))

(reg-sub :ingredients/units
  :<- [:recipes]
  (fn [recipes]
    (->> recipes
         (mapcat :recipe/cooked-with)
         (keep :cooked-with/unit)
         set)))
