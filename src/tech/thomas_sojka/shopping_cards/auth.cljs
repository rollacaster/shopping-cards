(ns tech.thomas-sojka.shopping-cards.auth
  (:require ["firebase/auth" :as auth]
            [re-frame.core :refer [dispatch dispatch-sync reg-event-fx]]
            [reagent.core :as r]
            [tech.thomas-sojka.shopping-cards.firebase :as firebase]))

(def auth
  (let [instance (auth/getAuth firebase/app)]
    (when goog.DEBUG
      (auth/connectAuthEmulator instance "http://127.0.0.1:9099"))
    instance))

(defonce user (r/atom :loading))
(defn user-sync []
  (auth/onAuthStateChanged auth
                           (fn [firebase-user]
                             (if firebase-user
                               (do
                                 (dispatch-sync [:app/load (js/Date.)])
                                 (reset! user
                                         {:displayName (.-displayName firebase-user)
                                          :uid (.-uid firebase-user)
                                          :email (.-email firebase-user)
                                          :photoURL (.-photoURL firebase-user)}))
                               (do
                                 (dispatch [:auth/logged-out (= "#/sort-ingredients" js/location.hash)])
                                 (reset! user :noauth))))))

(reg-event-fx :auth/logged-out
  (fn [{:keys [db]} [_ sorter?]]
    {:db (assoc (dissoc db :orders/drafts :orders/result :orders/saved :orders/status)
                :auth/return-to-sorter sorter?)
     :app/push-state [:route/login]}))

(reg-event-fx :auth/logged-in
  (fn [{:keys [db]}]
    {:db (dissoc db :auth/return-to-sorter)
     :app/push-state [(if (:auth/return-to-sorter db) :route/sort-ingredients :route/main)]}))
