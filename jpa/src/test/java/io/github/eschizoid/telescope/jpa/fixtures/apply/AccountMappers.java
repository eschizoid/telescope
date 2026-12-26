package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AccountChanges.ProfileChanges;
import io.github.eschizoid.telescope.jpa.fixtures.apply.DeliveryChanges.ItemOrder;

/**
 * An account's updaters, which the processor generates code for. The profile's identifier and
 * version need no word: the persistence mapping fills them in a profile the updater makes.
 */
public final class AccountMappers {

  private AccountMappers() {}

  public static final Updater<ProfileChanges, Profile> PROFILE = apply(ProfileChanges.class)
    .to(Profile.class)
    .setOnce(Profile::getSince)
    .to("day one");

  public static final Updater<AccountChanges, Account> ACCOUNT = apply(AccountChanges.class)
    .to(Account.class)
    .set(Account::getProfile)
    .from(AccountChanges::profile, PROFILE);

  public static final Updater<TicketChanges, Ticket> TICKET = apply(TicketChanges.class).to(Ticket.class);

  public static final Updater<AccountChanges, Account> RELAYED = apply(AccountChanges.class)
    .to(Account.class)
    .set(Account::getName)
    .fromService(Relay::name)
    .ignoring(AccountChanges::name)
    .set(Account::getProfile)
    .from(AccountChanges::profile, PROFILE);

  public static final Updater<ItemOrder, DeliveryItem> ITEM = apply(ItemOrder.class)
    .to(DeliveryItem.class)
    .matching(DeliveryItem::getId);

  public static final Updater<DeliveryChanges, Delivery> DELIVERY = apply(DeliveryChanges.class)
    .to(Delivery.class)
    .each(Delivery::getItems, ITEM);
}
