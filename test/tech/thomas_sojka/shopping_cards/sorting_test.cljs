(ns tech.thomas-sojka.shopping-cards.sorting-test
  (:require [cljs.test :refer-macros [deftest is]]
            [re-frame.core :as rf]
            [re-frame.db :as db]
            [tech.thomas-sojka.shopping-cards.db :refer [default-db]]
            [tech.thomas-sojka.shopping-cards.fixtures :as fixtures]
            [tech.thomas-sojka.shopping-cards.specs :as specs]
            [tech.thomas-sojka.shopping-cards.sorting :as sut]))

(deftest moving-ingredients
  (is (= ["b" "c" "a"] (sut/reorder ["a" "b" "c"] 0 2)))
  (is (= ["c" "a" "b"] (sut/reorder ["a" "b" "c"] 2 0)))
  (is (= ["a" "b"] (sut/reorder ["a" "b"] 0 0))))

(deftest changes-to-inventory
  (let [[a b c d] (map :ingredient/id fixtures/ingredients)]
    (is (= [b d c a]
           (sut/ordered-ids "kitchen" [d "removed" c a] fixtures/ingredients)))))

(deftest separate-saves
  (let [state {:orders/status :ready
               :orders/drafts {"kitchen" ["a" "b"] "penny" ["b" "a"]}}
        {:keys [db] write :firestore/update-doc}
        (sut/save-effects {:db state} [:orders/save "penny"])]
    (is (= "ingredient-orders" (:path write)))
    (is (= "penny" (:key write)))
    (is (= {:mode "penny" :ids ["b" "a"]} (:data write)))
    (is (= ["a" "b"] (get-in db [:orders/drafts "kitchen"])))
    (is (nil? (sut/save-effects {:db db} [:orders/save "penny"])))
    (is (nil? (sut/save-effects {:db state} [:orders/save "other"])))))

(deftest household-orders-drive-separate-lists
  (let [restore (rf/make-restore-fn)
        ids (mapv :ingredient/id fixtures/ingredients)
        meal (assoc fixtures/meal :date (js/Date.))]
    (try
      (reset! db/app-db (assoc default-db :ingredients fixtures/ingredients
                               :meals [meal]
                               :shopping-entries (mapv #(update % :shopping-item/id str)
                                                       fixtures/shopping-items)))
      (rf/dispatch-sync [:orders/loaded [{:mode "kitchen" :ids ids}
                                         {:mode "penny" :ids (vec (reverse ids))}]])
      (rf/dispatch-sync [:orders/edit "kitchen" (vec (reverse ids))])
      (is (= ids (mapv first @(rf/subscribe [:shopping-item/possible-items]))))
      (is (= (reverse (take 3 ids))
             (map :shopping-item/ingredient-id @(rf/subscribe [:shopping-entries]))))
      (rf/dispatch-sync [:orders/error "kitchen" nil])
      (is (= (reverse ids) @(rf/subscribe [:orders/draft "kitchen"])))
      (finally (restore)))))

(deftest review-preserves-pantry-rules
  (let [old {:ingredient/id "a" :ingredient/category :ingredient-category/backen}
        fields (sut/category-fields old :ingredient-category/brot&co)
        db (sut/update-categories {:ingredients [old]} "categories" {"a" fields})]
    (is (false? (specs/check-pantry? (first (:ingredients db)))))
    (is (true? (specs/check-pantry? (sut/category-fields
                                    {:ingredient/category :ingredient-category/gemüse}
                                    :ingredient-category/gewürze))))))

(deftest shopping-order-within-categories
  (let [ingredients (for [[id category] [["a" :gemüse] ["b" :obst] ["c" :obst]]]
                      {:ingredient/id id :ingredient/category (keyword "ingredient-category" (name category))})
        ids (sut/ordered-ids "penny" ["a" "c" "b"] ingredients)]
    (is (= ["c" "b" "a"] ids))
    (is (= ["b" "c" "a"] (sut/reorder-category ids ["c" "b"] 0 1)))))

(deftest kitchen-locations-are-independent
  (let [items [{:ingredient/id "a" :ingredient/kitchen-location "freezer"}
               {:ingredient/id "b" :ingredient/kitchen-location "fridge"}
               {:ingredient/id "c" :ingredient/kitchen-location "cupboard"}
               {:ingredient/id "d" :ingredient/kitchen-location "above-oven"}]
        saved ["a" "b" "c" "d"]]
    (is (= ["c" "b" "d" "a"] (sut/ordered-ids "kitchen" saved items)))
    (is (= saved (sut/ordered-ids "penny" saved items)))))

(deftest saved-group-order-and-renaming
  (let [custom "custom-12345678-1234-1234-1234-123456789abc"
        draft [[custom "Regal"] ["fridge" "Kühlschrank"] ["cupboard" "Vorratsschrank"]]
        state {:orders/status :ready :orders/drafts {"kitchen-groups" draft}}
        write (:firestore/update-doc (sut/save-effects {:db state} [:orders/save "kitchen-groups"]))
        options (sut/group-options "kitchen" (:data write))
        ingredients [{:ingredient/id "a" :ingredient/kitchen-location "cupboard"}
                     {:ingredient/id "b" :ingredient/kitchen-location custom}
                     {:ingredient/id "c" :ingredient/kitchen-location "fridge"}]]
    (is (= draft (take 3 options)))
    (is (= ["b" "c" "a"] (sut/ordered-ids "kitchen" ["a" "b" "c"] ingredients options)))
    (is (= ["a" "b" "c"] (sut/ordered-ids "penny" ["a" "b" "c"] ingredients)))))

(deftest ingredient-shop-changes
  (let [default-item {:ingredient/id "a" :ingredient/category :ingredient-category/gemüse}
        rewe-item {:ingredient/id "b" :ingredient/category :ingredient-category/gemüse
                   :ingredient/shop "rewe"}]
    (is (= {"a" {:ingredient/shop "rewe"}}
           (sut/set-shop-change {} default-item "rewe")))
    (is (= {}
           (sut/set-shop-change {"a" {:ingredient/shop "rewe"}} default-item "penny")))
    (is (= {"b" {:ingredient/shop "penny"}}
           (sut/set-shop-change {} rewe-item "penny")))
    (is (= {"a" {:ingredient/category :ingredient-category/obst :ingredient/shop "netto"}}
           (sut/set-shop-change {"a" {:ingredient/category :ingredient-category/obst}}
                                default-item "netto")))
    (let [changes {"a" {:ingredient/shop "amazon"} "b" {:ingredient/shop "penny"}}
          state {:orders/drafts {"categories" changes} :ingredients [default-item rewe-item]}
          {:keys [merges]} (:firestore/write-batch (sut/save-categories {:db state} [:categories/save "categories"]))
          updated (sut/update-categories state "categories" changes)]
      (is (= [["ingredients" "a" {:ingredient/shop "amazon"}]
              ["ingredients" "b" {:ingredient/shop "penny"}]]
             merges))
      (is (= ["amazon" "penny"] (mapv specs/shop (:ingredients updated)))))
    (is (= {"a" {:ingredient/check-pantry? false}}
           (sut/set-pantry-change {} default-item false)))
    (is (= {}
           (sut/set-pantry-change {"a" {:ingredient/check-pantry? false}} default-item true)))
    (doseq [[from to choice] [[:ingredient-category/gewürze :ingredient-category/obst false]
                              [:ingredient-category/obst :ingredient-category/gewürze true]]
            :let [item {:ingredient/id "a" :ingredient/category from}
                  draft {"a" {:ingredient/category to :ingredient/check-pantry? (not choice)}}]]
      (is (= {"a" {:ingredient/category to :ingredient/check-pantry? choice}}
             (sut/set-pantry-change draft item choice))))))
