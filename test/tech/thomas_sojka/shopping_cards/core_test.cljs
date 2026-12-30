(ns tech.thomas-sojka.shopping-cards.core-test
  (:require [reagent.dom :as dom]
            [re-frame.core :as rf]
            [cljs.test :as t :include-macros true]
            [promesa.core :as p]
            [tech.thomas-sojka.shopping-cards.auth :as auth]
            [tech.thomas-sojka.shopping-cards.firestore :as firestore]
            [tech.thomas-sojka.shopping-cards.core :as sut]
            [tech.thomas-sojka.shopping-cards.mocks :as mocks]
            [tech.thomas-sojka.shopping-cards.testing-library :refer [get-all-by-role
                                                                      get-by-role wait-for]]))

(def screen (js/document.createElement "div"))

(def restore (atom nil))

(defn setup-app []
  (reset! restore (rf/make-restore-fn))
  (set! (.-href js/location) "#")
  (set! (.-id screen) "app")
  (set! (.-className screen) "h-100")
  (js/document.body.appendChild screen)
  (mocks/overwrite-firestore)
  (with-redefs [firestore/init (fn [])
                auth/user-sync #(reset! auth/user :noauth)]
    (sut/init! {:container screen}))
  (rf/dispatch-sync [:app/load (js/Date.)]))

(defn teardown-app []
  (dom/unmount-component-at-node screen)
  (@restore)
  (.remove screen)
  (set! (.-href js/location) "#"))

(t/use-fixtures :each
  {:before setup-app
   :after teardown-app})

(t/deftest create-shopping-card
  (t/async done
    (-> (p/do
          (wait-for #(get-all-by-role screen "link" {:name "Mittagessen"}))
          (t/is (get-by-role screen "link" {:name "Einkaufsliste"}))
          (.click (first (get-all-by-role screen "link" {:name "Mittagessen"})))
          (wait-for #(get-by-role screen "button" {:name "Soup"}))
          (.click (get-by-role screen "button" {:name "Soup"}))
          (wait-for #(get-by-role screen "button" {:name "Fertig!"}))
          (.click (get-by-role screen "button" {:name "Fertig!"}))
          (wait-for #(get-by-role screen "checkbox" {:name "1 Carrot"}))
          (.click (get-by-role screen "checkbox" {:name "1 Carrot"}))
          (.click (get-by-role screen "button" {:name "Fertig!"}))
          (wait-for #(get-by-role screen "heading" {:name "Einkaufsliste"}))
          (let [rows (get-all-by-role screen "checkbox" {})]
            (t/is (= 3 (count rows)))
            (t/is (re-find #"1 Mushroom" (.-textContent screen)))
            (t/is (not (re-find #"1 Carrot" (.-textContent screen))))))
        (p/catch (fn [e] (t/is false (first (.split (.-message e) "\n")))))
        (p/finally done))))
